# AGENTS.md

WristSpan is an unofficial Android companion for COROS watches. The Java app is in `app/`; GitHub Actions runs the checked-in Gradle wrapper.

## Working rules

- Inspect the working tree before editing. Preserve unrelated changes and keep the diff focused on the request.
- Preserve app identity, data formats, and existing permissions unless the task specifically changes them. Never use uninstall or clear-data as routine verification.
- Keep keys, signing material, recordings, transcripts, device identifiers, and build outputs out of Git and logs. Use synthetic fixtures.

## Build and validate

- Use JDK 17, Android SDK Platform 35, and Build Tools 35.0.0. Install local Git hooks with `npm ci`.
- For Android changes run `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Host-only Java compilation is not enough.
- For hook changes run `npm run test:hooks`. Use Conventional Commit subjects. Do not claim device verification unless you ran it.

## Load only what the task needs

| Task | Read |
| --- | --- |
| Setup, Git hooks, build, signing, or installation | [Development](docs/development.md) |
| Module boundaries, recordings, Groq, shopping, or storage | [Architecture](docs/architecture.md) |
| Bluetooth control, Android Modes, or DND behavior | [Do Not Disturb sync](docs/dnd-sync.md) |
| UI, device, or release acceptance checks | [Verification](docs/verification.md) |

## Code Review Rules

- Treat data loss, unintended network uploads, writes to an existing watch schedule, and changes that break reconnect or capture as regressions.
- Use Android SDK APIs and named Android constants. Fix new lint errors rather than suppressing them to pass CI.
