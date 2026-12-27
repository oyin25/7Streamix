# 7Streamix

A cinematic media streaming client for **Android** and **Android TV**. Full-bleed artwork, provider/source selection, live TV shelves, and multi-device playback—built for both touch and remote navigation.

## Highlights

- **Cinematic home & discovery.** Full-bleed hero artwork, IMDb/TMDb ratings, watchlists, **Continue Watching**, and streaming-service quick filters.
- **TV & mobile layouts.** Dedicated D-pad/remote browsing on Android TV alongside a bottom-docked touch interface on phones.
- **Playback sources & add-ons.** Compare resolutions, codecs, seeders/peers, and provider rankings before launching playback.
- **Search & genres.** Fast search with voice/keyboard support, popular queries, and genre browsing.
- **Live channels.** Dedicated live sports/broadcast shelves alongside on-demand movies and series.

## Screenshots

<details open>
  <summary><strong>Page 1 of 5 — Services &amp; Catalogs</strong> (2 shots)</summary>
  <br>

  Multi-provider discovery and catalog views showing available streaming hubs and curated titles together.

  | Services Overview | Stream List |
  | :---: | :---: |
  | ![Streamix Services](assets/screenshots/streamix-services.png) | ![Stream List](assets/screenshots/stream-list.png) |
</details>

<details>
  <summary><strong>Page 2 of 5 — Platform Hubs</strong> (3 shots)</summary>
  <br>

  Dedicated service-filtered shelves (Prime Video, Hulu, Apple TV+) for jumping straight into a platform's catalog.

  | Prime Video | Hulu | Apple TV+ |
  | :---: | :---: | :---: |
  | ![Prime Video](assets/screenshots/stream-prime-vide9.png) | ![Hulu](assets/screenshots/stream-hulu.png) | ![Apple TV+](assets/screenshots/stream-apple.png) |
</details>

<details>
  <summary><strong>Page 3 of 5 — Details, Sources &amp; Selection</strong> (3 shots)</summary>
  <br>

  Title detail screens, source/provider pickers, and the selection flow before playback starts.

  | Details | New Source | Choosing |
  | :---: | :---: | :---: |
  | ![Details](assets/screenshots/streamix-new-details.png) | ![New Source](assets/screenshots/streamix-new-source.png) | ![Choosing](assets/screenshots/the-choosing.png) |
</details>

<details>
  <summary><strong>Page 4 of 5 — Search &amp; Continue Watching</strong> (3 shots)</summary>
  <br>

  Search results alongside resume shelves and progress-tracking/observer states across sessions.

  | Search | Continue Watching | Observer State |
  | :---: | :---: | :---: |
  | ![Search](assets/screenshots/streamix-new-search.png) | ![Continue Watching](assets/screenshots/continue-watching.png) | ![Continue Watching Observer](assets/screenshots/continue-watching-observe.png) |
</details>

<details>
  <summary><strong>Page 5 of 5 — Upgraded Experience</strong> (1 shot)</summary>
  <br>

  Updated layout and feature-upgrade presentation for newer builds.

  | Upgraded Streamix |
  | :---: |
  | ![Upgraded Streamix](assets/screenshots/upgraded-streamix.png) |
</details>

## Setup & Compatibility

- **Project layout:** Standard Android Gradle project (`app/`, `build.gradle`, `settings.gradle`).
- **Large native binaries:** `libtorrserver.so` (`arm64-v8a` and `armeabi-v7a`) is heavy for Git—prefer attaching release APKs/binaries to **GitHub Releases** rather than committing updates to `main`.
- **Sources & metadata:** Configure your own metadata keys and add-ons/providers locally; this repository does not bundle copyrighted media.

## Building

1. Open the project in Android Studio (or build with Gradle).
2. Sync dependencies and assemble your debug/release APK for your target ABI.

## Contributing

Contributions are welcome for UI, playback, Android TV navigation, bug fixes, and performance improvements. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a Pull Request—especially regarding the project's developer-support/payment system and contributor terms.

## License

**7Streamix** is source-available under a custom license—see [LICENSE.md](LICENSE.md) for full details.

- You are welcome to **read the code** and **submit Pull Requests**.
- You may **not** redistribute modified APKs, use the code commercially, or bypass/remove the payment and subscription system that supports development.
