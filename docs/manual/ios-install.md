---
title: Install on iPhone and iPad
summary: Put PokeDaisy on an iPhone or iPad with AltStore or SideStore, add your games through the Files app, and keep it running.
section: start
order: 87
keywords: [ios, iphone, ipad, apple, ipa, sideload, sideloading, altstore, sidestore, sideloadly, apple id, developer mode, files app, refresh, expired, seven days, 7 days, app expired, untrusted developer]
---

PokeDaisy runs on iPhone and iPad too: Game Boy, Game Boy Color, Game Boy Advance and DS games, with the same library,
companion, `SETTINGS` and touch controls as on Android. It isn't on the App Store, so you install it yourself from its
`.ipa` file with a sideloading app. This page takes you from the download to your first game.

> [!WARNING]
> The iPhone and iPad version is new and in the betas for now, and some of Android's features aren't on it yet, 3DS
> games among them. If something goes wrong, [tell us](https://pokedaisy.com/feedback/#bug) which device and which game
> you used.

## What you need

- **An iPhone or iPad on iOS 16 or newer** (iPadOS 16 or newer).
- **A computer** (Windows or Mac) for the first install, and an Apple ID. A free one works.
- **Your own games.** PokeDaisy comes with no games. Use ROMs you dumped yourself from cartridges you own: `.gba`, `.gb`,
  `.gbc` or `.nds` files.

## Download it

Download `PokeDaisy.ipa` from the [release page](https://pokedaisy.com/releases/) of the version you want. Betas carry it
on their own page; once a version is out for everyone it's also on the [download section](https://pokedaisy.com/#download-ios).

## Install it with AltStore or SideStore

An app from outside the App Store has to be signed with your own Apple ID before the device runs it. AltStore and
SideStore do that for you, and renew it:

1. Install AltStore (altstore.io) or SideStore (sidestore.io) on your device, following its own guide. AltStore needs
   AltServer running on your computer; SideStore needs a computer only for its first setup.
2. Put `PokeDaisy.ipa` on the device, in the Files app (AirDrop it, or download it on the device in Safari).
3. In AltStore or SideStore, open **My Apps**, tap **+** and pick `PokeDaisy.ipa`. Sign in with your Apple ID when it
   asks. PokeDaisy appears on your Home Screen when it's done.
4. On iOS 16 or newer, the first time you open an app installed this way, iOS asks for **Developer Mode**: turn it on
   in **Settings > Privacy & Security > Developer Mode**, and restart when it asks.

Sideloadly (on a Windows PC or a Mac) installs an `.ipa` too: plug the device in, drop `PokeDaisy.ipa` on Sideloadly,
enter your Apple ID and press **Start**. If iOS then says the developer isn't trusted, go to **Settings > General > VPN &
Device Management**, tap your Apple ID and **Trust**.

## Keep it running

With a free Apple ID, an installed app runs for **seven days**, then won't open until it's signed again. AltStore and
SideStore renew it by themselves in the background (AltStore while AltServer is on the same Wi-Fi), or when you tap
**Refresh All** in **My Apps**. Renewing keeps your games, saves and settings. A paid Apple Developer account signs it
for a year.

A free Apple ID can have three sideloaded apps on a device at a time.

## Add your games

PokeDaisy's folder shows in the Files app, under **On My iPhone** (or **On My iPad**) > **PokeDaisy**:

- **From the app:** in the library, tap **+** and pick your games in Files. PokeDaisy copies each one into its `roms`
  folder.
- **From your computer:** copy them into `PokeDaisy/roms` with the Files app, or with Finder (a Mac) or iTunes (Windows)
  under the device's **Files** tab.

Your battery saves are in `PokeDaisy/saves`, named after each game, the way RetroArch and mGBA name them: copy a save
there with the same name as its game to carry on with it, or use the game's **LOAD SAVE** in the library. Save states are
in `PokeDaisy/states`.

## Updates

Install the new version's `PokeDaisy.ipa` the same way, over the one you have: your games, saves and settings stay.

## Controls

Touch controls show over the game, and a Bluetooth controller (an Xbox, PlayStation or MFi pad) works as soon as it's
connected: the touch controls step aside while you play with it. Rebind its buttons in `SETTINGS > CONTROLS`, as on
Android: see [Controls](controls.md).
