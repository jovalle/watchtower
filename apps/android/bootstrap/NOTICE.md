# Bootstrap Dependency Notices

Watchtower Remote Startup uses [libadb-android 3.1.1](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) under its Apache-2.0 license option for local Android Wireless Debugging.

- Its pairing implementation uses [spake2-java 2.2.1](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1), licensed under LGPL-3.0.
- The TLS provider is [Conscrypt 2.5.3](https://github.com/google/conscrypt/tree/2.5.3), licensed under Apache-2.0.
- Certificate generation uses [Bouncy Castle Java 1.81](https://github.com/bcgit/bc-java/tree/r1rv81), distributed under the Bouncy Castle license.

You can replace the pairing library dependency and rebuild and sign the companion from this source with `./gradlew :bootstrap:assembleDebug`.
