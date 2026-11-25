# Kiosk Power

A tiny Android app for the hallway kiosk (Apolosign, Android 16, not rooted) that lets
Home Assistant shut the tablet down cleanly before a smart switch cuts its power.

Normal apps can't power Android off, so it runs the shutdown as the ADB shell user
through **Shizuku**. A Shizuku build that starts itself on boot is needed (stock Shizuku
must be started by hand after every reboot) — e.g. thedjchi's Shizuku fork with
**Start on boot (wireless debugging)** and **Watchdog** on.

## HTTP API (port 2325)

Every request needs `Authorization: Bearer <token>` (or `X-Token: <token>`). The token
is shown in the app.

| Request | Does |
|---|---|
| `GET /status` | `{"shizuku":"ready","shizuku_uid":2000,...}` — `ready`, `not_running`, `no_permission`, `unsupported` |
| `POST /shutdown` | Replies `200 {"result":"shutting_down"}`, then runs `svc power shutdown` (fallback `reboot -p`) 1.5 s later. `503` if Shizuku isn't ready |
| `POST /reboot` | Same, but restarts |

## Set-up on the tablet

1. Developer options → turn on **Wireless debugging** (needs Wi-Fi).
2. Install the Shizuku fork, pair it (Wireless debugging → Pair device with pairing code), start it.
3. In Shizuku's settings, grant/enable **Start on boot (wireless debugging)** and **Watchdog**
   (it needs WRITE_SECURE_SETTINGS — the fork walks you through granting it).
4. Install the Kiosk Power APK (from the GitHub Actions run's artifact).
5. Open Kiosk Power → **Grant Shizuku permission** → Allow.
6. **Let it run in the background** → Allow.
7. Note the URL and token. Test with **Test: shut down now**, then restore power.
8. Reboot once and check the app shows "Shizuku: ready" again without touching anything.

## Building

GitHub Actions builds `app-release.apk` on every push to `main` (see the run's artifacts).
Without signing secrets it's signed with the runner's throwaway debug key, which changes
every run — so updates won't install over the previous version. To keep one key, add repo
secrets `KP_KEYSTORE_B64`, `KP_STORE_PASSWORD`, `KP_KEY_ALIAS`, `KP_KEY_PASSWORD`.

The Home Assistant side is in `ha/kiosk_power.yaml`.
