# demo\ — one-click launchers for the furniture-scan demo (Windows side)

The scan server runs **inside WSL2** (an Ubuntu distro with the NVIDIA GPU via CUDA) because the PyTorch/CUDA
wheels are Linux-only. The code lives here in `..\scan\` (source of truth, git); `start-server.cmd` copies it
into the WSL runtime folder (which also holds the ~8 GB Python env, the ~3 GB model checkpoints and the `runs/`
results) and starts the server there.

## Setup (once)

```bat
copy demo\config.example.cmd demo\config.local.cmd
notepad demo\config.local.cmd
```

`config.local.cmd` is git-ignored. Every launcher loads it and stops with a hint if it is missing.

| variable | meaning |
|---|---|
| `EIT_WSL_DISTRO` | WSL distro that runs the server (`wsl -l -v`) |
| `EIT_WSL_USER` | Linux user in that distro |
| `EIT_WSL_DIR` | runtime folder as a Linux path, e.g. `~/eit-scan` (no spaces) |
| `EIT_WSL_UNC` | the same folder seen from Windows, e.g. `\\wsl$\Ubuntu\home\<user>\eit-scan` |
| `EIT_PORT` | server port on localhost (default 8787; must match `EITSCAN_PORT` in `scan\config.local.sh`) |

## Launchers

| file | what it does |
|---|---|
| `start-server.cmd` | sync `..\scan` → WSL (robocopy `/E`, never touches `.venv`, `models`, `runs`, `logs`), start the server, open http://localhost:8787 |
| `status.cmd` | runs `scripts/status.sh` in WSL: health JSON, GPU memory, last log lines, phone route check |
| `restart-server.cmd` | stop + start (use when a job hangs or the model never loads) |
| `stop-server.cmd` | stop the server (frees GPU/RAM) |
| `upload-video.cmd <video> [known_height_cm]` | fallback: upload a video from this PC to the server and open the result |

All of them end with `pause` so a double-clicked window stays open. Scripted use: `set EIT_NO_BROWSER=1` stops
`start-server.cmd`/`restart-server.cmd` from opening a browser, and `< nul` answers the `pause`, e.g.
`cmd /c "set EIT_NO_BROWSER=1&& demo\start-server.cmd < nul"`.

Phone access: the phone camera needs HTTPS, so the phone uses a Tailscale Serve URL such as
`https://<pc-name>.<tailnet>.ts.net:8443/` (forwarded to the server on 127.0.0.1:8787). It is configured in
`scan\config.local.sh`; the UI shows it as a QR code ("Show QR for phone"). Full demo script:
`..\docs\demo-script.md`. Project overview: `..\README.md`.
