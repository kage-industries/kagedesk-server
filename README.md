<div align="center">
  <img src="https://raw.githubusercontent.com/kage-industries/kage/main/apps/kage/ios/Runner/Assets.xcassets/AppIcon.appiconset/AppIcon.png" alt="Kage logo" width="128" />
  <img src="https://raw.githubusercontent.com/Suwayomi/Suwayomi-Server/master/server/src/main/resources/icon/faviconlogo.png" alt="Suwayomi logo" width="128" />
  <h1>Kagedesk Server</h1>
</div>

Kagedesk is the server inside [Kage](https://github.com/kage-industries/kage), a manga reader
for Android and iOS. It runs [Mihon (Tachiyomi)](https://mihon.app) extensions, so that Kage can
search their sources and read manga from them.

It is a small fork of [Suwayomi-Server](https://github.com/Suwayomi/Suwayomi-Server). It keeps
only what the extensions need, behind a small JSON API. If you want a complete manga server with
a web page, library and downloads, use Suwayomi-Server.

Kagedesk hosts no content of its own and is not affiliated with any content provider.

## Usage

Kage starts the server by itself. To try it on a computer, get `kagedesk-server.jar` from the
[latest release](https://github.com/kage-industries/kagedesk-server/releases/latest) and run it
with Java 21 or newer:

```bash
java -Dsuwayomi.rootDir=data -Dsuwayomi.port=4567 -Dsuwayomi.password=secret -jar kagedesk-server.jar
curl -H 'Authorization: Bearer secret' http://127.0.0.1:4567/version
```

It only listens on `127.0.0.1`, and every request needs the password. All calls are in
[`Routes.kt`](server/src/main/kotlin/suwayomi/tachidesk/Routes.kt), and their JSON is in
[`Models.kt`](server/src/main/kotlin/suwayomi/tachidesk/Models.kt).

## Credits

- [Suwayomi-Server](https://github.com/Suwayomi/Suwayomi-Server), which this server is a fork of.
- [TachiWeb-Server](https://github.com/Tachiweb/TachiWeb-server), where the `AndroidCompat` module
  was originally developed by [@null-dev](https://github.com/null-dev). Apache License 2.0,
  Copyright 2019 Andy Bao and contributors.
- [Mihon (Tachiyomi)](https://github.com/mihonapp/mihon), which parts of the code come from. Apache
  License 2.0, Copyright 2015 Javier Tomás.

## License

Copyright (C) Contributors to the Suwayomi project

This project is licensed under the [Mozilla Public License 2.0](LICENSE).
