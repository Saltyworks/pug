# Pug

Pug is a private, end-to-end encrypted messenger for Android. It supports
messages, emojis, file sharing, groups, and voice and video calls.

Pug is peer to peer: there is no Pug server holding your messages or your
account. Your account lives on your phone, and conversations travel directly
between devices over an encrypted connection.

Pug is built on the open source Jami communication platform and is free
software under the GNU General Public License v3 (see `COPYING`).

## Download

Get the latest APK from the
[Releases page](https://github.com/Saltyworks/pug/releases/latest).

To install it, open the downloaded file on your phone and allow your browser
or file manager to install apps when Android asks.

## Updates

Pug checks this repository for a new release when it starts, and you can also
use **Check for updates** in the menu. When an update is available, Pug
downloads it and opens Android's install screen. Updates install over the
existing app and keep your accounts and conversations.

## Building

Every push to `master` builds a signed APK with GitHub Actions
(`.github/workflows/android.yml`) and publishes it as a release. The first
build compiles all native libraries and takes a few hours. Later builds reuse
the cached libraries and are much faster.

To build locally you need the Android SDK with NDK `30.0.16248370`, CMake
`4.1.2`, JDK 25, Node.js 22, Rust with the Android targets, and SWIG 4.4. Then:

```sh
git submodule update --init
for p in patches/daemon/*.patch; do git -C daemon apply "$PWD/$p"; done
cd daemon/bin/jni && PACKAGEDIR="$PWD/../../../jami-android/libjamiclient/src/main/java" ./make-swig.sh && cd -
cd jami-android && ./gradlew -Parchs=arm64-v8a assembleNoPushDebug
```

### Release signing

Release builds are signed with the key stored in these repository secrets:
`PUG_KEYSTORE_BASE64`, `PUG_KEYSTORE_PASSWORD`, `PUG_KEY_ALIAS` and
`PUG_KEY_PASSWORD`. Keep a backup of the keystore: updates only install when
they are signed with the same key.
