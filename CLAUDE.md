# Project memory — eit (EiT group 7: furniture dimensions from a phone scan)

Read `BRIEF.md` first: it is the project brief (repo map, how it was built, demo script, glossary). The task for
a session comes from the user or from a task brief. Historical task briefs, milestone records and the 22 Oct
hand-over are in `docs\history\`. If `CLAUDE.local.md` exists, it holds this machine's specifics (WSL distro,
user, runtime folder, local paths); read it too.

## Layout — two parts

- **SpaceWise Android app**, a native client of the scan server: `app\`, the root Gradle files,
  `tools\install.cmd`, `FurniScan-debug.apk` (old local build artefact). The original on-device ARCore app
  ("FurniScan") was removed on 16 Dec 2026 (ADR-011); it is only in git history.
- **Web scan**, the cross-platform demo: `scan\` (Python package `eitscan`, FastAPI server, `web\index.html`,
  Depth Anything 3 on a laptop GPU). `demo\` holds its Windows launchers.
- `docs\` holds the documentation (app architecture and decisions; scoping/requirements/validation of the
  original ARCore plan; `web-scan-notes.md`, `existing-solutions.md`, `demo-script.md`) and `docs\history\`.
- `sources\` (course material) and `tasks\` (task briefs for agent sessions) are local-only and git-ignored.

## Rules for the whole repo

- Everything stays inside this folder. `sources/` is read-only course material.
- Work autonomously to completion; never pause for confirmation. Mark assumptions `[CHECK: ...]`.
- No text-to-speech / audio, anywhere.
- Never `git add -A`: add explicit paths. `FurniScan-debug.apk` is an untracked (git-ignored) 13 MB artefact
  and must stay out of git.
- Machine-specific values (hostnames, IPs, user names, absolute paths) go into git-ignored local files
  (`CLAUDE.local.md`, `demo\config.local.cmd`, `scan\config.local.sh`), never into tracked files.
- Document as you go in `docs/` (scoping, architecture, requirements, validation, decisions) — these feed the
  EiT technical implementation report due 23 Dec 2026.

## Rules for the Android app

- Stack: Kotlin, Jetpack Compose, Gradle wrapper; networking with HttpURLConnection + org.json (no ARCore, no
  extra network libraries). Windows 11, JDK 17, Android SDK at `%LOCALAPPDATA%\Android\Sdk`, no Android Studio.
- It is a client of the scan server and mirrors `scan\web\index.html`: keep the two in step (same wording,
  settings and API); the 3D view is the server's `web\viewer.html`.
- Build and test: `gradlew.bat assembleDebug testDebugUnitTest lintDebug`; it must stay green.
- Milestone records are in `docs\history\milestones\`; write `04-validated.md` there only when milestone 4 is
  really reached (validation table filled with real measurements).

## Rules for `scan\`

- The code runs in WSL2 (Linux, NVIDIA GPU via CUDA), not on Windows.
- The source of truth is `scan\` here (git). The WSL runtime folder is a copy that also holds `.venv`, `models`,
  `runs` and `logs`. Edit here, never there.
- Sync and start via `demo\start-server.cmd` (robocopy into WSL, then `scripts/start.sh`); settings in
  `demo\config.local.cmd` (template `demo\config.example.cmd`).
