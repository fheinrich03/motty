package main

import (
	"bufio"
	"context"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base32"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/url"
	"os"
	"os/signal"
	"os/user"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"

	"rsc.io/qr"
)

// QR pairing: `motty-host pair` adds a throwaway key to authorized_keys that may only run
// `motty-host pair-accept` and expires after a few minutes, and shows a QR code with the host's
// address, host key and the throwaway private key. The app logs in with it and hands over its own
// public key; pair-accept removes the throwaway entry at once and adds the phone's key once the
// user typed y at the waiting `pair`. No server and no extra port: only sshd.

const (
	defaultPairTTL = 10 * time.Minute
	// How long pair-accept waits for the answer at the terminal once a phone connected.
	pairAnswerWait = 3 * time.Minute
)

// pairPoll is how often pair and pair-accept look for each other's files (shorter in tests).
var pairPoll = 250 * time.Millisecond

var pairIDPattern = regexp.MustCompile(`^[a-z0-9]{1,32}$`)

// pairingState is pairing/<id>.json: what pair-accept needs to finish the pairing `pair` started.
type pairingState struct {
	ID             string    `json:"id"`
	Expires        time.Time `json:"expires"`
	AuthorizedKeys string    `json:"authorized_keys"`
	User           string    `json:"user"`
	Pid            int       `json:"pid"`
}

// pairRequest is pairing/<id>.request, written by pair-accept for the confirmation prompt.
type pairRequest struct {
	Name        string `json:"name"`
	Fingerprint string `json:"fingerprint"`
	Entry       string `json:"entry"`
}

// pairingDir does not follow XDG_STATE_HOME: sshd starts pair-accept without the variables the
// user's terminal may set, and both sides have to meet in the same place.
func (e *env) pairingDir() string {
	return filepath.Join(e.home, ".local", "state", "motty-host", "pairing")
}

func (e *env) authorizedKeys() string { return filepath.Join(e.home, ".ssh", "authorized_keys") }

func pairFile(dir, id, ext string) string { return filepath.Join(dir, id+ext) }

// --- pair (QR mode) ---

func (a *app) pairQR(args []string) error {
	fs := a.flags("pair")
	address := fs.String("address", "", "address the phone connects to (default: Tailscale, else LAN)")
	port := fs.Int("port", 22, "SSH port the phone connects to")
	userName := fs.String("user", "", "user to log in as (default: the current user)")
	ttl := fs.Duration("ttl", defaultPairTTL, "how long the code is valid")
	hostKeyFile := fs.String("host-key", "", "host public key the phone pins (default: /etc/ssh/ssh_host_{ed25519,ecdsa,rsa}_key.pub)")
	authorizedKeysFile := fs.String("authorized-keys", a.env.authorizedKeys(), "authorized_keys file sshd reads")
	name := fs.String("name", "", "host name shown in the app (default: this machine's name)")
	asText := fs.Bool("text", false, "also print the code as text, to paste in the app instead of scanning")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 0 {
		return errors.New("usage: motty-host pair [--address ADDR] [--port N] [--ttl 10m] [--text]")
	}
	if *ttl <= 0 || *ttl > time.Hour {
		return errors.New("--ttl must be between 1s and 1h")
	}
	if *port < 1 || *port > 65535 {
		return errors.New("--port must be between 1 and 65535")
	}
	bin, err := os.Executable()
	if err != nil {
		return err
	}
	if bin, err = filepath.Abs(bin); err != nil {
		return err
	}
	if shellQuote(bin) != bin {
		// The forced command goes through the login shell (sh, bash, zsh or fish), unquoted.
		return fmt.Errorf("motty-host is at %q; move it to a path without spaces or quotes", bin)
	}
	if *userName == "" {
		*userName = currentUser()
	}
	keyType, hostFingerprint, err := readHostKey(*hostKeyFile)
	if err != nil {
		return err
	}
	how := "given with --address"
	if *address == "" {
		if *address, how, err = pairAddress(); err != nil {
			return err
		}
	}
	if *name == "" {
		*name = strings.TrimSuffix(hostname(), ".local")
	}

	publicKey, privateKey, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		return err
	}
	id := newPairID()
	expires := a.now().Add(*ttl).Truncate(time.Second)
	dir := a.env.pairingDir()
	state := pairingState{ID: id, Expires: expires, AuthorizedKeys: *authorizedKeysFile, User: *userName, Pid: os.Getpid()}
	a.cleanupPairings()
	defer a.endPairing(state)
	now := a.now()
	err = editAuthorizedKeys(dir, state.AuthorizedKeys, func(data []byte) ([]byte, error) {
		data, _ = removePairEntries(data, func(_ string, at time.Time) bool { return !at.After(now) })
		return appendLine(data, pairEntry(id, expires, bin, publicKey)), nil
	})
	if err != nil {
		return err
	}
	if err := writeJSONFile(pairFile(dir, id, ".json"), state); err != nil {
		return err
	}

	code := pairCode(*address, *port, *userName, *name, keyType, hostFingerprint, privateKey.Seed(), expires)
	if err := printQR(a.stdout, code); err != nil {
		return err
	}
	fmt.Fprintf(a.stdout, "\nScan this in motty: Add host › Pair with a QR code.\n")
	fmt.Fprintf(a.stdout, "The phone logs in as %s at %s:%d (%s).\n", *userName, *address, *port, how)
	fmt.Fprintf(a.stdout, "Host key %s %s\n", keyType, hostFingerprint)
	fmt.Fprintf(a.stdout, "The code works once, until %s. Ctrl-C cancels.\n", expires.Local().Format("15:04:05"))
	if *asText {
		fmt.Fprintf(a.stdout, "\nCode: %s\n", code)
	}
	fmt.Fprintln(a.stdout, "\nWaiting for the phone...")
	return a.awaitPhone(state)
}

// awaitPhone waits for pair-accept's request, asks the user and hands the answer over.
func (a *app) awaitPhone(state pairingState) error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM, syscall.SIGHUP)
	defer stop()
	dir := a.env.pairingDir()
	var request pairRequest
	for {
		if data, err := os.ReadFile(pairFile(dir, state.ID, ".request")); err == nil && json.Unmarshal(data, &request) == nil {
			break
		}
		if !a.now().Before(state.Expires) {
			return errors.New("the code expired before a phone used it; run motty-host pair again")
		}
		select {
		case <-ctx.Done():
			return errors.New("cancelled")
		case <-time.After(pairPoll):
		}
	}

	fmt.Fprintf(a.stdout, "\nPhone %q wants to log in as %s with the key\n  %s\n", request.Name, state.User, request.Fingerprint)
	fmt.Fprint(a.stdout, "motty shows the same fingerprint. Accept? [y/N] ")
	answers := make(chan string, 1)
	go func() {
		line, _ := bufio.NewReader(a.stdin).ReadString('\n')
		answers <- strings.ToLower(strings.TrimSpace(line))
	}()
	var answer string
	select {
	case <-ctx.Done():
		fmt.Fprintln(a.stdout)
	case answer = <-answers:
	}
	decision := "reject"
	if answer == "y" || answer == "yes" {
		decision = "accept"
	}
	if err := os.WriteFile(pairFile(dir, state.ID, ".decision"), []byte(decision), 0o600); err != nil {
		return err
	}
	// pair-accept answers the phone, then leaves a result; the pairing files go when pair ends.
	deadline := a.now().Add(10 * time.Second)
	for a.now().Before(deadline) {
		result, err := os.ReadFile(pairFile(dir, state.ID, ".result"))
		if err != nil {
			time.Sleep(pairPoll)
			continue
		}
		switch string(result) {
		case "ok":
			fmt.Fprintf(a.stdout, "Added the phone's key to %s. motty logs in with it from now on.\n", state.AuthorizedKeys)
			return nil
		case "declined":
			return errors.New("not accepted; nothing was added")
		default:
			return fmt.Errorf("adding the key failed: %s", result)
		}
	}
	if decision != "accept" {
		return errors.New("not accepted; nothing was added")
	}
	return errors.New("the phone stopped waiting; nothing was added. Run motty-host pair again")
}

// endPairing removes the throwaway entry (if pair-accept did not already) and the pairing files.
func (a *app) endPairing(state pairingState) {
	dir := a.env.pairingDir()
	editAuthorizedKeys(dir, state.AuthorizedKeys, func(data []byte) ([]byte, error) {
		out, _ := removePairEntries(data, func(id string, _ time.Time) bool { return id == state.ID })
		return out, nil
	})
	for _, ext := range []string{".json", ".request", ".decision", ".result"} {
		os.Remove(pairFile(dir, state.ID, ext))
	}
}

// cleanupPairings ends pairings whose `pair` is gone (killed, or the machine rebooted) and whose
// code has expired, including their entries in authorized_keys.
func (a *app) cleanupPairings() {
	dir := a.env.pairingDir()
	names, _ := filepath.Glob(filepath.Join(dir, "*.json"))
	for _, name := range names {
		var state pairingState
		data, err := os.ReadFile(name)
		if err != nil || json.Unmarshal(data, &state) != nil || !pairIDPattern.MatchString(state.ID) {
			continue
		}
		if processAlive(state.Pid) && state.Pid != os.Getpid() || a.now().Before(state.Expires.Add(pairAnswerWait)) {
			continue
		}
		a.endPairing(state)
	}
}

// --- pair-accept (the throwaway key's forced command) ---

type pairAcceptInput struct {
	PublicKey string `json:"public_key"`
	Name      string `json:"name"`
}

type pairAcceptReport struct {
	Version     int    `json:"version"`
	OK          bool   `json:"ok"`
	Error       string `json:"error,omitempty"`
	Host        string `json:"host,omitempty"`
	User        string `json:"user,omitempty"`
	Fingerprint string `json:"fingerprint,omitempty"`
	Bin         string `json:"bin,omitempty"`
}

// pairAccept runs as the throwaway key's forced command, with the phone's request on stdin. It
// always prints a report; a refusal is ok: false with exit status 0, like `answer --json`.
func (a *app) pairAccept(args []string) error {
	if len(args) != 1 || !pairIDPattern.MatchString(args[0]) {
		return errors.New("usage: motty-host pair-accept ID (run by sshd for a pairing code)")
	}
	report, err := a.acceptPhone(args[0])
	if err != nil {
		return a.printJSON(pairAcceptReport{Version: jsonVersion, Error: err.Error()})
	}
	return a.printJSON(report)
}

func (a *app) acceptPhone(id string) (pairAcceptReport, error) {
	dir := a.env.pairingDir()
	var state pairingState
	data, err := os.ReadFile(pairFile(dir, id, ".json"))
	if err != nil || json.Unmarshal(data, &state) != nil || state.ID != id {
		// `pair` is gone without cleaning up: still use the entry up.
		editAuthorizedKeys(dir, a.env.authorizedKeys(), func(data []byte) ([]byte, error) {
			out, _ := removePairEntries(data, func(entry string, _ time.Time) bool { return entry == id })
			return out, nil
		})
		return pairAcceptReport{}, errors.New("this pairing code is no longer valid; run motty-host pair again")
	}
	// One shot: nobody else logs in with this code, whatever happens next.
	err = editAuthorizedKeys(dir, state.AuthorizedKeys, func(data []byte) ([]byte, error) {
		out, _ := removePairEntries(data, func(entry string, _ time.Time) bool { return entry == id })
		return out, nil
	})
	if err != nil {
		return pairAcceptReport{}, fmt.Errorf("removing the pairing key failed: %v", err)
	}
	if !a.now().Before(state.Expires) {
		return pairAcceptReport{}, errors.New("this pairing code has expired; run motty-host pair again")
	}
	var input pairAcceptInput
	raw, _ := io.ReadAll(io.LimitReader(a.stdin, 16<<10))
	if err := json.Unmarshal(raw, &input); err != nil {
		return pairAcceptReport{}, errors.New("expected {\"public_key\": ..., \"name\": ...} on stdin")
	}
	blob, err := parsePhoneKey(input.PublicKey)
	if err != nil {
		return pairAcceptReport{}, err
	}
	request := pairRequest{Name: truncateName(input.Name), Fingerprint: fingerprint(blob), Entry: phoneEntry(blob, input.Name)}
	claim, err := os.OpenFile(pairFile(dir, id, ".request"), os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o600)
	if err != nil {
		return pairAcceptReport{}, errors.New("this pairing code was already used; run motty-host pair again")
	}
	encoded, _ := json.Marshal(request)
	_, err = claim.Write(encoded)
	if closeErr := claim.Close(); err == nil {
		err = closeErr
	}
	if err != nil {
		return pairAcceptReport{}, err
	}

	decision, err := a.awaitPairDecision(state)
	if err != nil {
		return pairAcceptReport{}, err
	}
	if decision != "accept" {
		os.WriteFile(pairFile(dir, id, ".result"), []byte("declined"), 0o600)
		return pairAcceptReport{}, errors.New("declined on the host")
	}
	err = editAuthorizedKeys(dir, state.AuthorizedKeys, func(data []byte) ([]byte, error) {
		if hasKey(data, blob) {
			return data, nil
		}
		return appendLine(data, request.Entry), nil
	})
	result := "ok"
	if err != nil {
		result = err.Error()
	}
	os.WriteFile(pairFile(dir, id, ".result"), []byte(result), 0o600)
	if err != nil {
		return pairAcceptReport{}, fmt.Errorf("adding the key failed: %v", err)
	}
	bin, _ := os.Executable()
	return pairAcceptReport{Version: jsonVersion, OK: true, Host: hostname(), User: state.User, Fingerprint: request.Fingerprint, Bin: bin}, nil
}

// awaitPairDecision waits for the y/N answer at the terminal where `pair` runs.
func (a *app) awaitPairDecision(state pairingState) (string, error) {
	dir := a.env.pairingDir()
	deadline := a.now().Add(pairAnswerWait)
	for a.now().Before(deadline) {
		if data, err := os.ReadFile(pairFile(dir, state.ID, ".decision")); err == nil {
			return string(data), nil
		}
		if !processAlive(state.Pid) {
			return "", errors.New("motty-host pair is no longer running on the host")
		}
		time.Sleep(pairPoll)
	}
	return "", errors.New("nobody confirmed on the host in time")
}

// --- helpers ---

func truncateName(name string) string {
	name = strings.Map(func(r rune) rune {
		if r < 0x20 || r == 0x7f {
			return -1
		}
		return r
	}, name)
	if runes := []rune(name); len(runes) > 60 {
		name = string(runes[:60])
	}
	return name
}

func newPairID() string {
	buf := make([]byte, 10)
	rand.Read(buf)
	return strings.ToLower(base32.StdEncoding.WithPadding(base32.NoPadding).EncodeToString(buf))
}

func currentUser() string {
	if u, err := user.Current(); err == nil && u.Username != "" {
		return u.Username
	}
	return os.Getenv("USER")
}

func writeJSONFile(path string, v any) error {
	data, err := json.Marshal(v)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	return writeFileAtomic(path, data, 0o600)
}

// base64URL turns standard base64 into the URL alphabet, which needs no escaping in the code.
var base64URL = strings.NewReplacer("+", "-", "/", "_")

// pairCode is the QR content. The key is the throwaway key's 32-byte seed, which keeps the code
// small enough to scan from a terminal. The host key fingerprint is in the URL alphabet too.
func pairCode(address string, port int, userName, name, keyType, hostFingerprint string, seed []byte, expires time.Time) string {
	values := url.Values{
		"v": {"1"},
		"h": {address},
		"p": {strconv.Itoa(port)},
		"u": {userName},
		"n": {name},
		"t": {keyType},
		"f": {base64URL.Replace(strings.TrimPrefix(hostFingerprint, "SHA256:"))},
		"k": {base64.RawURLEncoding.EncodeToString(seed)},
		"e": {strconv.FormatInt(expires.Unix(), 10)},
	}
	return "motty://pair?" + values.Encode()
}

var hostKeyFiles = []string{
	"/etc/ssh/ssh_host_ed25519_key.pub",
	"/etc/ssh/ssh_host_ecdsa_key.pub",
	"/etc/ssh/ssh_host_rsa_key.pub",
}

// readHostKey returns the type and fingerprint of the host key the phone pins: the given file, or
// the first of sshd's default host keys (Ed25519 first, which motty asks sshd for).
func readHostKey(path string) (string, string, error) {
	paths := hostKeyFiles
	if path != "" {
		paths = []string{path}
	}
	for _, p := range paths {
		data, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		fields := strings.Fields(string(data))
		if len(fields) < 2 {
			return "", "", fmt.Errorf("%s: not a public key", p)
		}
		blob, err := base64.StdEncoding.DecodeString(fields[1])
		if err != nil {
			return "", "", fmt.Errorf("%s: %v", p, err)
		}
		return fields[0], fingerprint(blob), nil
	}
	return "", "", fmt.Errorf("found no host key in %s; pass --host-key", strings.Join(paths, ", "))
}

type interfaceAddress struct {
	name string
	ip   net.IP
}

// pairAddress picks the address the phone should use: Tailscale (100.64.0.0/10) works from
// anywhere, so it wins; otherwise a private LAN address, which needs the same network.
func pairAddress() (string, string, error) {
	var addresses []interfaceAddress
	interfaces, err := net.Interfaces()
	if err != nil {
		return "", "", err
	}
	for _, iface := range interfaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, _ := iface.Addrs()
		for _, addr := range addrs {
			if ipNet, ok := addr.(*net.IPNet); ok {
				addresses = append(addresses, interfaceAddress{iface.Name, ipNet.IP})
			}
		}
	}
	address, how := chooseAddress(addresses)
	if address == "" {
		return "", "", errors.New("found no Tailscale or LAN address; pass --address")
	}
	return address, how, nil
}

var (
	tailscaleRange = mustCIDR("100.64.0.0/10")
	lanRanges      = []*net.IPNet{mustCIDR("192.168.0.0/16"), mustCIDR("10.0.0.0/8"), mustCIDR("172.16.0.0/12")}
	virtualPrefix  = regexp.MustCompile(`^(docker|br-|veth|virbr|vmnet|vboxnet|bridge|cni|flannel|lxc|lxd|podman)`)
)

func mustCIDR(cidr string) *net.IPNet {
	_, ipNet, err := net.ParseCIDR(cidr)
	if err != nil {
		panic(err)
	}
	return ipNet
}

func chooseAddress(addresses []interfaceAddress) (string, string) {
	for _, address := range addresses {
		if ip := address.ip.To4(); ip != nil && tailscaleRange.Contains(ip) {
			return ip.String(), "Tailscale; the phone needs Tailscale too, then it works from anywhere"
		}
	}
	for _, lan := range lanRanges {
		for _, address := range addresses {
			if ip := address.ip.To4(); ip != nil && lan.Contains(ip) && !virtualPrefix.MatchString(address.name) {
				return ip.String(), "LAN; the phone must be on the same network. Tailscale on both works from anywhere"
			}
		}
	}
	return "", ""
}

// printQR draws the code with half blocks, black on white so it scans on dark terminals too.
func printQR(w io.Writer, text string) error {
	code, err := qr.Encode(text, qr.M)
	if err != nil {
		return err
	}
	const quiet = 2
	dark := func(x, y int) bool {
		return x >= 0 && y >= 0 && x < code.Size && y < code.Size && code.Black(x, y)
	}
	var out strings.Builder
	for y := -quiet; y < code.Size+quiet; y += 2 {
		out.WriteString("\x1b[30;107m")
		for x := -quiet; x < code.Size+quiet; x++ {
			top, bottom := dark(x, y), dark(x, y+1)
			switch {
			case top && bottom:
				out.WriteString("█")
			case top:
				out.WriteString("▀")
			case bottom:
				out.WriteString("▄")
			default:
				out.WriteString(" ")
			}
		}
		out.WriteString("\x1b[0m\n")
	}
	_, err = io.WriteString(w, out.String())
	return err
}
