# Third-party notices

motty is licensed under GPL-3.0-or-later (see [LICENSE](LICENSE)). Builds of motty include the following third-party software.

| Component | License | Source |
| --- | --- | --- |
| libghostty-vt 1.1.0 | MIT | https://github.com/ghostty-org/ghostty |
| Highway 1.2.0 (in libghostty-vt) | Apache-2.0 OR BSD-3-Clause | https://github.com/google/highway |
| simdutf 9.0.0 (in libghostty-vt) | Apache-2.0 OR MIT | https://github.com/simdutf/simdutf |
| uucode 0.2.0 (in libghostty-vt) | MIT AND Unicode-3.0 | https://deps.files.ghostty.org/uucode-1fb73433bba5d93366c57f23ff2e9d7939746500.tar.gz |
| translate_c 2.0.0 (in libghostty-vt) | MIT | https://deps.files.ghostty.org/translate_c-02ff0c523fb92a38939b04d0145c4a9602a74d56.tar.gz |
| wuffs 0.4.0-alpha.10 (in libghostty-vt) | Apache-2.0 OR MIT | https://deps.files.ghostty.org/wuffs-7411f488fe2e2c205c3d3b3d28638b7356522930.tar.gz |
| tinyasr, commit `caecfc07cc1ebc5cc13337642ae7641c56455a6d` (speech recognition and tinylid) | Apache-2.0 | https://github.com/dkaraush/tinyasr |
| Rust standard library (in tinyasr) | MIT OR Apache-2.0 | https://github.com/rust-lang/rust |
| sshj 0.50.0 | Apache-2.0 | https://github.com/hierynomus/sshj |
| Bouncy Castle 1.87 (bcprov, bcpkix, bcutil) | MIT | https://www.bouncycastle.org/ |
| SLF4J API 2.0.17 | MIT | https://www.slf4j.org/ |
| UnifiedPush Android connector 3.3.6 | Apache-2.0 | https://codeberg.org/UnifiedPush/android-connector |
| Google Tink 1.24.0 with protobuf-java and Gson (used by the UnifiedPush connector) | Apache-2.0 / BSD-3-Clause | https://github.com/tink-crypto/tink-java |
| AndroidX, Jetpack Compose, Material Icons | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| ZXing Android Embedded 4.3.0 with ZXing core 3.4.1 (QR code scanner) | Apache-2.0 | https://github.com/journeyapps/zxing-android-embedded |
| mosh-client (mosh 1.4.0), mosh4android release `android-2026.11.12` | GPL-3.0-or-later | https://github.com/connectbot/mosh4android/tree/android-2026.11.12 |
| Protocol Buffers 36.2 with Abseil (in mosh-client) | BSD-3-Clause / Apache-2.0 | https://github.com/protocolbuffers/protobuf |
| nettle 4.0 (in mosh-client) | LGPL-3.0-or-later OR GPL-2.0-or-later | https://git.lysator.liu.se/nettle/nettle |
| GMP 6.2.1 (in mosh-client) | LGPL-3.0-or-later OR GPL-2.0-or-later | https://gmplib.org/ |
| ncurses 6.4 (in mosh-client, and its `xterm-256color` terminfo entry) | MIT-style (X11) | https://invisible-island.net/ncurses/ |
| zlib 1.4 (in mosh-client) | Zlib | https://github.com/madler/zlib |
| LLVM libc++ (in mosh-client) | Apache-2.0 WITH LLVM-exception | https://github.com/llvm/llvm-project |
| Claude Code and OpenCode marks from Simple Icons 16.42.0 (`app/src/main/res/drawable/ic_agent_claude_code.xml`, `ic_agent_opencode.xml`) | CC0-1.0 | https://github.com/simple-icons/simple-icons |
| Codex mark from Lobe Icons 1.107.0 (`app/src/main/res/drawable/ic_agent_codex.xml`) | MIT | https://github.com/lobehub/lobe-icons |

The list of libghostty-vt's bundled projects comes from `deps/libghostty-vt-third-party.json` in its source tarball; their license texts are in that tarball and its dependency tarball.

Dictation downloads these files on first use; they are not in the APK. They come from the official tinyasr repository on Hugging Face, https://huggingface.co/TelegramMessenger/TinyASR, revision `e536ec4abc61625b162a37275b9bdb6b23c1cc5d`:

| File | License |
| --- | --- |
| tinyasr speech models `en-ru-uk.tzf`, `fr-de.tzf` and the language identifier `tinylid.bin` | Apache-2.0; trained mainly on [YODAS v3](https://huggingface.co/datasets/espnet/yodas3) (ESPnet, CC BY 3.0) |
| Silero VAD `silero_vad.onnx` | MIT, https://github.com/snakers4/silero-vad |

The instrumented tests contain two short clips from LibriVox recordings, which are in the public domain: the introductions of *Alice's Adventures in Wonderland*, chapter 1 (https://archive.org/details/alice_in_wonderland_librivox) and *Alice's Abenteuer im Wunderland*, chapter 1 (https://archive.org/details/alices_abenteuer_0911).

## Agent icons

The agent icons show which coding agent runs where. They are the products' marks, redrawn as Android vector drawables (paths unchanged, arc flags written out): Claude Code (`claudecode`) and OpenCode (`opencode`) from [Simple Icons](https://simpleicons.org/) 16.42.0, released under CC0-1.0 (Simple Icons took the OpenCode mark from OpenCode's repository, `packages/identity/mark.svg`); Codex (`codex`, monochrome) from [Lobe Icons](https://github.com/lobehub/lobe-icons) 1.107.0 (npm `@lobehub/icons-static-svg`). Claude Code is a trademark of Anthropic, Codex of OpenAI, OpenCode of its authors; motty only uses them to name the agent and is not affiliated with or endorsed by them. Agents without an icon get a generic robot from Material Icons.

Lobe Icons license:

```
MIT License

Copyright (c) 2023 LobeHub

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## motty-host

The host helper `motty-host` (in `host/`, built separately from the APK) includes [rsc.io/qr](https://github.com/rsc/qr) 0.2.0, BSD-3-Clause, to draw the pairing QR code:

```
Copyright (c) 2009 The Go Authors. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

   * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
   * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

For the release picker of `motty-host update --select` it also includes these Go modules; each module's license text is in its source at the version listed (the Go module proxy serves it):

| Module | Version | License |
| --- | --- | --- |
| [github.com/ktr0731/go-fuzzyfinder](https://github.com/ktr0731/go-fuzzyfinder) | 0.9.0 | MIT |
| [github.com/ktr0731/go-ansisgr](https://github.com/ktr0731/go-ansisgr) | 0.1.0 | MIT |
| [github.com/gdamore/tcell/v2](https://github.com/gdamore/tcell) | 2.6.0 | Apache-2.0 |
| [github.com/gdamore/encoding](https://github.com/gdamore/encoding) | 1.0.1 | Apache-2.0 |
| [github.com/nsf/termbox-go](https://github.com/nsf/termbox-go) | 1.1.1 | MIT |
| [github.com/mattn/go-runewidth](https://github.com/mattn/go-runewidth) | 0.0.16 | MIT |
| [github.com/rivo/uniseg](https://github.com/rivo/uniseg) | 0.4.7 | MIT |
| [github.com/lucasb-eyer/go-colorful](https://github.com/lucasb-eyer/go-colorful) | 1.2.0 | MIT |
| [github.com/pkg/errors](https://github.com/pkg/errors) | 0.9.1 | BSD-2-Clause |
| [golang.org/x/sys](https://go.googlesource.com/sys) | 0.32.0 | BSD-3-Clause |
| [golang.org/x/term](https://go.googlesource.com/term) | 0.31.0 | BSD-3-Clause |
| [golang.org/x/text](https://go.googlesource.com/text) | 0.24.0 | BSD-3-Clause |

## mosh-client

motty runs `mosh-client` from mosh 1.4.0 (https://mosh.org, GPL-3.0-or-later) as a separate program. The APK contains the prebuilt executable (as `lib/<abi>/libmosh-client.so`) and the `xterm-256color` terminfo entry from the CI releases of [connectbot/mosh4android](https://github.com/connectbot/mosh4android), release `android-2026.11.12`, commit `362e1b20080535c5b9ead23a209d4989734d1a9d`. `native/mosh/fetch-mosh-client.sh` downloads them and checks their SHA-256.

The complete corresponding source code of these binaries is that repository at that commit; its `android/build-android-release-assets.sh` builds them with the Android NDK from mosh and the libraries listed above (static), at the versions pinned in that script. The mosh license text is `COPYING` in that repository and the same GPL-3.0 text as motty's [LICENSE](LICENSE).

## libghostty-vt

```
MIT License

Copyright (c) 2024 Mitchell Hashimoto, Ghostty contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
