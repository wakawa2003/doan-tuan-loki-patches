<!-- HEADER_START -->
# <img src="../../assets/icons/com.truecaller.png" width="36" height="36" align="top" alt=""> Truecaller

![version](https://img.shields.io/badge/version-26.46.7-2563eb?style=for-the-badge&labelColor=0d1117) ![patches](https://img.shields.io/badge/patches-4-14b8a6?style=for-the-badge&labelColor=0d1117) ![file](https://img.shields.io/badge/file-APKM-0ea5e9?style=for-the-badge&labelColor=0d1117) ![menu](https://img.shields.io/badge/menu-Profile%20menu%20%C2%B7%20Settings-6e7681?style=for-the-badge&labelColor=0d1117)

[← All apps](../../README.md#apps)&nbsp;&nbsp;•&nbsp;&nbsp;`com.truecaller`&nbsp;&nbsp;•&nbsp;&nbsp;[v3.8.1](https://github.com/lokesh-sparrow/loki-patches/releases/tag/v3.8.1)

**🎯 Supported versions:** `26.47.6` · `26.46.7`
<!-- HEADER_END -->

## Features

| Feature | What you get |
|---|---|
| ⭐ **Premium features** | Gold plan, premium badge, incognito, ghost call, extended spam blocking, announce call |
| 🚫 **No ads** | Call history, after-call screen, search results and the rest of the app (its own patch, works without premium) |
| 📵 **No after-call screen** | The screen Truecaller shows when a call ends is skipped, missed calls included, with a switch in the Loki Patches menu |
| 🎙️ **Call recording** | Every incoming and outgoing call is recorded automatically, named after the caller and kept in Loki Patches › Calls › Recordings |
| 🕵️ **Anonymous viewing and search** | Opening a profile or searching a number does not tell the other person, with switches in Loki Patches › Privacy |
| ☁️ **Google sign-in, Drive backup and notifications** | Through MicroG-RE (optional patch) |

## How-to

### Open the Loki Patches menu

Open it from the profile menu or **Settings**: the entry with the puzzle icon, where Truecaller showed its Android watch entry, or long press the Truecaller icon on your home screen → **Loki Patches**.

### Show or hide the after-call screen

Loki Patches → **Calls** → **Hide after-call screen**. It applies from the next call; no restart needed.

### Record calls

1. Patch Truecaller with **Call recording (Truecaller)** ticked (it is on by default).
2. Open Loki Patches → **Calls**, leave **Record calls** on, and tap **Allow microphone access** when Android asks.
3. Take a call as usual. When it ends, open Loki Patches → **Recordings**: every saved call is listed with the
   caller's name, the time and the length, and a tap plays it. Long press a recording to share it, open it in another
   app, or delete it. **Calls** → **Recordings** opens the same list.

Each file is named `date_time_Incoming_Name.m4a` (or `Outgoing`), using the contact name from the call log, and is
saved in **Music/Loki Call Recordings** on the phone, so a file manager or USB copy can take it out. Recordings made
by older builds are moved there automatically.

To hear one contact's calls from their own call history, open that contact in Truecaller → **Calls** and tap the
three-dot menu → **View call recording**. The list opens filtered to that person; **Show all recordings** clears the
filter.

**Both sides of the call:** Android 10 and newer do not give third-party apps the call-audio source. The patch tries
it first anyway (a few manufacturer ROMs allow it), then voice communication, then the microphone. On most phones
the other person is heard only through the phone's microphone, so put the call on speaker for a louder recording.
Capturing both sides cleanly needs root or a system install, which this patch cannot do.

**Only calls that use the phone's call screen are recorded** (normal cellular calls). Calls inside WhatsApp, Zalo,
Messenger and other internet-call apps do not go through that call state and are not recorded.

Recording calls may require everyone's consent where you live. You are responsible for how you use it.

### Sign in with Google and back up to Drive

1. Install [MicroG-RE](https://github.com/MorpheApp/microg-RE) and sign in to your Google account in it.
2. In Morphe Manager, tick **GmsCore support (Truecaller)** when you patch Truecaller.
3. Use **Continue with Google** in Truecaller as usual.
4. Turn on backup in Truecaller's settings; it is saved to your Google Drive through MicroG-RE.

## FAQ

**Which file do I download?**
The **APKM** bundle from APKMirror, version 26.47.6.

**Record calls is on, but no file appears.**
Allow the microphone permission in Loki Patches → **Calls**. The recorder also needs Truecaller to be running for the
call: keep it as the default phone app and turn off battery optimisation for it, otherwise Android may kill the call
screen. If your Truecaller build offers its own call recording,
turn it off: two recorders cannot use the microphone at the same time.

**Why is the other side quiet?**
See **Both sides of the call** above: Android blocks the real call-audio source for third-party apps on Android 10+.
Use the speaker, or root the phone and install the app as a system app.

**The recording is silent even with the microphone allowed.**
Open Loki Patches → **Calls** → **Audio source** and try **Microphone** or **Voice communication**; the patch then
records with that source first. Automatic mode already skips a source after six seconds of digital silence and tries
the next one. A recording whose name ends in `_Silent` heard nothing at all: on that phone Android muted every input
during the call, which third-party apps cannot work around without root or a system install.

**Some premium screens are empty.**
Features whose content comes from Truecaller's servers (who viewed me, who searched for me, caller ID for unknown
numbers, fraud insurance) open but stay empty, because their data is not in the app.

## Patches

<!-- PATCHES_START -->
| 💊&nbsp;Patch | 📜&nbsp;Description | ⚙️&nbsp;Options |
|---|---|---|
| **Call recording (Truecaller)** | Records incoming and outgoing calls automatically, names each file after the caller and keeps a playable history in Loki Patches. |  |
| **Enable premium features (Truecaller)** | Turns on the premium features the app decides on the phone, plus switches to hide the after-call screen and to view profiles and search privately. |  |
| **GmsCore support (Truecaller)** | Google sign-in, Drive backup and notifications work through MicroG-RE instead of Google Play services. MicroG-RE must be installed and signed in. |  |
| **Hide ads (Truecaller)** | Removes ads from the call history, the after-call screen, search results and the rest of the app. |  |
<!-- PATCHES_END -->
