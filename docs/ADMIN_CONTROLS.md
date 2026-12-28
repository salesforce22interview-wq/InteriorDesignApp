# Inteqo — Admin Controls & Updates Guide

## 1. Device Access Control (`devices.json`)

Inteqo checks [`devices.json`](../devices.json) from GitHub on startup to decide whether a device is allowed to use the app.

```json
{
  "requireApproval": true,
  "offlineGraceDays": 7,
  "approved": ["INTQ-A1B2-C3D4"],
  "suspended": []
}
```

### How to manage devices
1. Open `devices.json` on GitHub (on your phone or browser) and click **Edit** (pencil icon).
2. **Approve a device:** Add its Device ID (shown on the app's lock screen, e.g. `INTQ-A1B2-C3D4`) to the `"approved"` list.
3. **Suspend a device:** Move or add its Device ID to the `"suspended"` list. The next time the app opens online, it locks to **"Device suspended"**.
4. **Open mode (no approval needed):** Set `"requireApproval": false` if you want anyone to use the app while still being able to suspend specific IDs.
5. **Offline grace period:** `"offlineGraceDays"` (default `7`) controls how many days an approved device can run without internet (e.g. on site visits) before it must reconnect to verify.
6. Commit the change on GitHub — the user can tap **Retry** in the app immediately.

> Note: No rebuild is required when editing `devices.json`; changes take effect immediately.

---

## 2. In-App 1-Tap Updates

- Tap the **cloud-download icon** in Inteqo's top bar on the home screen to download and install the latest `Inteqo-debug.apk` directly from GitHub Releases.
- The first time you use it, Android will ask you to allow **"Install unknown apps"** for Inteqo — enable that once, then tap the update icon again.
