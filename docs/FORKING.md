# Making your own fork

1. **Fork on GitHub** and build with the commands in the README.
2. **Change the app identity** so your builds don't collide with the original: `applicationId` / `namespace` in
   `app/build.gradle.kts`, and `upgradeUuid`, `packageName` and `vendor` in `desktop/build.gradle.kts`.
3. **Point updates at your own releases repo:** `repo` in `shared/.../update/UpdateChecker.kt`. Make a public repo,
   publish releases tagged `android-vX.Y.Z` / `windows-vX.Y.Z` with the APK / MSI attached, as Pre-release first,
   then untick Pre-release to approve. Or remove the Updates screen.
4. **Make your own Android signing key** (Android Studio > Build > Generate Signed Bundle / APK > create new) and put
   `storeFile`, `storePassword`, `keyAlias`, `keyPassword` in `%USERPROFILE%\.onefinity-signing\keystore.properties`.
   Never commit it.
5. **Bump versions** in both build files for every build you hand out.

Using an AI assistant: open the repo in Claude Code (or another agent); it reads `CLAUDE.md` / `AGENTS.md`. Ask it
to say what it couldn't test, and air-cut before trusting anything that moves the machine.

License: GPL v3 or later. If you share builds, share your source.
