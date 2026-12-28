package main

import (
	"errors"
	"strings"
)

const opencodeMarker = "// motty-host: managed file"

// errForeignPlugin means a file motty-host did not write sits where its plugin would go.
var errForeignPlugin = errors.New("a plugin file that motty-host did not write is in the way")

// opencodePlugin is an OpenCode V2 server plugin. It subscribes to the server's event stream and
// runs `motty-host hook opencode <kind> <json>` when a session goes idle or asks for permission.
// The default export is a plain { id, setup } object, which is what Plugin.define returns, so the
// file needs no package import.
func opencodePlugin(bin string) string {
	quotedBin, _ := marshalCompact(bin)
	return opencodeMarker + `, written by "motty-host install"; "motty-host uninstall" removes it.
// Wakes the motty app on the phone when an OpenCode session finishes or asks for permission.
import { spawn } from "node:child_process"

const BIN = ` + string(quotedBin) + `

function report(kind, data, directory) {
  try {
    const payload = JSON.stringify({ ...data, directory: data.directory ?? directory })
    const child = spawn(BIN, ["hook", "opencode", kind, payload], { stdio: "ignore", detached: true })
    child.on("error", () => {})
    child.unref()
  } catch {}
}

export default {
  id: "motty-host",
  setup(ctx) {
    const directory = ctx.location?.directory
    const controller = new AbortController()
    void (async () => {
      try {
        const types = ["session.status", "session.idle", "permission.asked"]
        for await (const event of ctx.event.subscribe({ types, signal: controller.signal })) {
          const data = event.data ?? {}
          if (event.type === "permission.asked") report("permission", data, directory)
          else if (event.type === "session.idle") report("idle", data, directory)
          else if (event.type === "session.status" && data.status?.type === "idle") report("idle", data, directory)
        }
      } catch {}
    })()
    return () => controller.abort()
  },
}
`
}

func isMottyPlugin(data []byte) bool { return strings.HasPrefix(string(data), opencodeMarker) }
