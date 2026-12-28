# Sending over WiFi

`wifi` asks a Brother machine who it is and how much room it has, and sends it a design. The protocol was worked out
by other open source projects. It is the one of Brother's *Design Database Transfer*, which nobody here has downloaded,
run or taken apart.

**Sending worked on one SE700, from the app, on 2026-12-28.** [Tried on a machine](#tried-on-a-machine) says which
facts that confirms. The rest of this page comes from the other projects. Every test runs against `FakeMachine` on this
computer.

## Trying it

In PowerShell, in the folder of the repository:

```powershell
.\gradlew.bat -q :cli:run --args="sewtest --out sewtest"
.\gradlew.bat -q :cli:run --args="machine info 192.168.1.50 --verbose"
.\gradlew.bat -q :cli:run --args="machine status 192.168.1.50 --verbose"
.\gradlew.bat -q :cli:run --args="machine send 192.168.1.50 sewtest/T1_FLIP.pes --verbose"
```

In the Terminal of a Mac:

```bash
./gradlew -q :cli:run --args="sewtest --out sewtest"
./gradlew -q :cli:run --args="machine info 192.168.1.50 --verbose"
./gradlew -q :cli:run --args="machine status 192.168.1.50 --verbose"
./gradlew -q :cli:run --args="machine send 192.168.1.50 sewtest/T1_FLIP.pes --verbose"
```

Use the address that the machine shows in its wireless LAN settings. The whole output can be shared: serial numbers,
names and every value that isn't known to be harmless only show how long they are. The one exception is an answer that
can't be read. It is shown as it came, after a line that says so, and may hold a serial number or a name.

Gradle reports every exit code other than 0 as a failed task. The message above that report is the one that counts.

## The protocol as we use it

| Fact | From |
|---|---|
| HTTPS on port 443, a certificate signed by itself, no pairing, no password | all four |
| TLS 1.2 with `TLS_RSA_WITH_AES_256_GCM_SHA384` | Ember Bridge |
| `User-Agent: Design Database Transfer`, or no answer | all four |
| `Accept-Language: 1046`, `Cache-Control: no-cache` | mac-stitch-drop, Ember Bridge |
| `GET /info` gives JSON. A machine that takes designs has `pedxml` in `apis` | mac-stitch-drop |
| `features.embwidth` and `embheight` in 0.1 mm | mac-stitch-drop |
| `features.postsize` is the largest file it takes, in bytes | Ember Bridge, ZigZag |
| Status: `POST /sewing/sewing.cgi` with `req_sessionid=0&req_appid=23&req_appver=1.2.0&req_appstate=2` | mac-stitch-drop |
| The status answer is XML with the root `respose_info`, misspelled by the firmware | mac-stitch-drop |
| `upload_size` and `upload_freesize` are the whole and the free memory in bytes | Ember Bridge, mac-stitch-drop |
| `error_code` 0 means fine. No source says what another number means | Ember Bridge |
| Send: the same path, a multipart form with `req_parameter` (`req_appver=100`, `req_appstate=3`) and `myfile` | mac-stitch-drop |
| No space after `:` and `;` in the headers of the parts, a boundary of 27 dashes and 12 hex digits | mac-stitch-drop, Ember Bridge |
| The answer to a design is HTTP 204. Ember Bridge, mac-stitch-drop and ZigZag take any 200 as well | mac-stitch-drop |
| The machine gives the design a name of its own, such as `32770.PES` | Ember Bridge |
| Waiting times: 6 s to connect, 25 s for an answer, 120 s for a design | Ember Bridge |
| The designs are in a pocket for WiFi, which is emptied when the machine is switched off | ZigZag, no model named |

mac-stitch-drop is the one that says it was tested on an SE700.

**File types.** mac-stitch-drop and ZigZag send `.pes`, `.dst`, `.phc`, `.phx` and `.pen`, Ember Bridge all but `.pen`.
Stitchwren sends what it can check and write itself: `.pes` and `.dst`.

**Telling machines apart.** `/info` has `serial` and `machine-id`. Ember Bridge remembers `serial`. The one example of a
certificate name in the sources, `56;2;1;1.73.local`, holds the model number and the firmware version and no serial
number. No source says whether two machines have different keys. So the certificate shows that something changed, and
not which machine it is.

**Where the sources differ, and the second form.** What follows is what ZigZag's own text claims, and we haven't
checked any of it. It says that firmware differs: that DDT 1.2.0, Brother's program, sends both POSTs as multipart with
the parameters as `text/plain`, and that its machine answers anything else with HTTP 500. Its code sends
`req_appver=120` in that form. It names the descriptions that it was written from, one of which it describes as taken
from the DDT 1.2.0 program. It also says that sending over Wi-Fi is not yet tested from ZigZag on a real machine. We
read ZigZag only. The owner of Stitchwren allowed this form all the same.

When the status question gets HTTP 500, Stitchwren asks it once more in this second form, since the question changes
nothing on the machine, and sends the one design in the form that worked. `machine status` says which one that was. A
design is never sent twice.

## What Stitchwren adds

- It only connects to 10/8, 172.16/12, 192.168/16, 169.254/16, fc00::/7 and fe80::/10, without a proxy, and follows no
  redirect. A name is looked up once. When the address that gets contacted is written otherwise than you typed it, it
  is shown first.
- It remembers the certificate of each address in `~/.stitchwren/machine-certificates.properties` on first contact. A
  send stops when it differs, before any request. `--accept-certificate` with the shown fingerprint allows it. It is
  remembered for the spelling that you type, so a name or another address of the same machine starts fresh, and a
  change isn't noticed there. When that file is damaged, nothing is sent until you delete it.
- It asks `/info` and the status before a design leaves, and sends only a design that passed the check for saving.
  A design larger than the sewing field that the machine reports is not sent either.
- What it sends is not always byte for byte your file. The design is written again, as for saving, and read back to
  compare. A PES file with design objects arrives in the short form, and holds its name. `machine send` says when the
  bytes differ.
- The app can stop a send until the connection for the design stands. It is asked once, before the first byte of the
  design, and after a no nothing of the design is sent.
- From the first byte of a design on, only HTTP 204, or 200 with `error_code` 0, after the whole design counts as
  accepted. Everything else is reported as unknown: 200 with an empty body, which other projects take as success, and
  also a refusal such as 400, even when it comes before the machine had the whole design, since nobody knows what it
  kept. Change that when a real machine shows it (#16).
- After an accepted design it asks once for the status, to tell which name the machine gave it. All of that has 5 s,
  and nothing that goes wrong there changes that the design was accepted.
- Java 25 switches off `TLS_RSA_*` for the whole program. Stitchwren takes that one entry out of
  `jdk.tls.disabledAlgorithms`, and first names Java's usual suites in `jdk.tls.client.cipherSuites`, so that other
  connections don't offer the old encryption. This has to happen before the program first uses TLS
  (`MachineClient.prepareEncryption()`).
- Two certificates that Java can't handle: one with an empty subject or issuer can't be read, and Stitchwren says so.
  One signed with MD5 ends with `handshake_failure`, which shows as a device that isn't a Brother machine.

## Tried on a machine

Confirmed on one SE700, on 2026-12-28, from the app:

- "Find my machine" found it in the home network, and the app connected to it.
- A design arrived over WiFi.
- The machine had renamed it, and it could be opened there.
- The size was right in the app and on the machine.
- It was sewn without a mistake.

Not confirmed:

- Which name the design got, which keys lead to it, and whether it looks like `32770.PES`.
- Whether it is still there after the machine was switched off.
- Whether a second design replaces the first.
- Whether the colors were right on the screen of the machine.
- Which firmware the machine has, and which encryption and which form of the requests it took.
- Whether it answers 204.
- Whether `upload_freesize` is in bytes on the SE700.
- What it does when it is full, sewing or asleep.
- Whether it accepts a connection per request, one right after the other.
- Whether the certificate stays the same after it was switched off, updated or reset.
- Whether a Mac asks about devices in the local network.
- Anything about the commands of `cli`.
