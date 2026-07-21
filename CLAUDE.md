# Nova-style Lawnchair fork

Personal fork of [Lawnchair](https://github.com/LawnchairLauncher/lawnchair) `16-dev`, customized to replace **Nova Launcher** (now effectively unmaintained). Goal: reproduce the specific Nova dock + drawer layout the owner relies on, disable everything unwanted, and stay close enough to upstream to keep pulling in changes.

Fork: <https://github.com/andrewramsay/lawnchair> · Target device: **Pixel 8a / GrapheneOS (Android 17)**, portrait only.

**App identity:** the fork uses its own applicationId `app.lawnchair.nova` (debug: `app.lawnchair.nova.debug`), so it coexists with any stock Lawnchair and installs cleanly. Release label: "Lawnchair Nova". Release is signed with a dedicated keystore (`nova-release.jks` + `keystore.properties`, both gitignored, kept at repo root so they ride the existing Seafile sync across all 3 machines — same signature everywhere, so release updates install cleanly on every machine). Note: our builds can't update-install over a stock Lawnchair (different signature) — different package id avoids that entirely.

## Motivation / what Nova gave us that other launchers don't

- **Dock of folders** just above the nav bar: tight, no wasted gap, each folder holds up to ~6 apps and shows 4 preview icons. Tapping opens a folder *directly adjacent* to the dock with minimal padding and **no labels**. This is the #1 pain point — other launchers leave big gaps and oversized/padded folders.
- **App-drawer categories as swipeable looping tabs** (e.g. Apps / System / Bike / Less used). Each app belongs to exactly one category, assigned via long-press. Swipe horizontally, wrapping around.
- **Double-tap home → open app drawer** (preferred over swipe).
- Minimal everything else: no search, no widgets, no At-a-Glance, no icon packs, no gestures beyond double-tap, no animations, no rotation, no notification dots.

## Core principle: don't strip, gate

To keep upstream rebases clean:
1. **Prefer new files + preference-gated hooks** over editing core Launcher3 files. Where a core edit is unavoidable (`DeviceProfile`, `ActivityAllAppsContainerView`, `Folder`), keep it a small, clearly-commented, preference-guarded block.
2. **Flip defaults, don't delete.** Change `defaultValue` (or `R.bool.config_default_*` in `lawnchair/res/values/config.xml`) for features that already have toggles.
3. New prefs go in **`PreferenceManager2`** (DataStore) with a `nova_`-prefixed key so they're greppable, and so backup covers them automatically (see Backup below).

## Build & run

```bash
# Debug APK (app.lawnchair.nightly.debug) — fast build, slower runtime
./gradlew :installLawnWithQuickstepNightlyDebug
# Release APK (app.lawnchair.nightly) — R8 minified, faster runtime, slower build.
# Signed with dedicated nova-release.jks via keystore.properties (repo root, gitignored, Seafile-synced).
./gradlew :installLawnWithQuickstepNightlyRelease
```
Debug and release are **separate installs** (`.debug` suffix). To move config between
them, use in-app Backup → Restore (also the Phase 5 backup test).

Variant dimensions: `app`(lawn) × `recents`(withQuickstep) × `channel`(github/nightly/play). We use **nightly** (installs as `app.lawnchair.nightly`, sits alongside stock Lawnchair). Device: `48091JEKB00237`.
Env: SDK at `~/Android/Sdk` via `local.properties`; submodule `platform_frameworks_libs_systemui` must be initialized (`git submodule update --init --recursive`). JDK 21.

### ⚠️ Build gotcha — Compose `$stable` crash after Kotlin edits
Incremental / Gradle build-cache reuse can desync Compose synthetic `$stable` fields, producing a runtime crash on launch:
`java.lang.NoSuchFieldError: No field $stable ... BasePreferenceManager$StringPref` at `ThemeKt.isSelectedThemeDark`.
It survives a plain `./gradlew clean` (the persistent build-cache restores the poisoned artifacts). **Fix: force a true from-scratch recompile** —
```bash
./gradlew --no-build-cache --rerun-tasks :installLawnWithQuickstepNightlyDebug
```
Not a code bug. Do this whenever a debug build crashes with a `$stable`/`NoSuchFieldError` after editing Kotlin.
Verify a build actually launched (no default-home needed): `adb logcat -c; adb shell monkey -p app.lawnchair.nightly.debug -c android.intent.category.LAUNCHER 1; sleep 5; adb logcat -d | grep -iE "NoSuchFieldError|FATAL"`.

## Repo layout note

Core Launcher3 (AOSP): `src/com/android/launcher3/...` and `quickstep/...`.
Lawnchair additions (Kotlin + Compose settings): `lawnchair/src/app/lawnchair/...`.
Two preference systems: legacy SharedPreferences `preferences/PreferenceManager.kt`; modern DataStore `preferences2/PreferenceManager2.kt` (use this for new prefs). Compose settings screens: `lawnchair/src/app/lawnchair/ui/preferences/destinations/`.

## Maintenance workflow

- `origin` = our fork, `upstream` = LawnchairLauncher. Work on branch `nova` off `16-dev`; tag `upstream-base` marks the baseline commit.
- Periodically: `git fetch upstream && git rebase upstream/16-dev`. After Phase 1, do a trial rebase to confirm the guarding-preference pattern holds.

## Implementation plan & state

Full plan: `/home/adr/.claude/plans/i-have-been-using-effervescent-glacier.md`. Order: dock/folders → disable-features → category drawer → backup.

Legend: ☐ todo · ◐ in progress · ☑ done

## Outstanding / next session (resume here)

Phases 1–5 done and committed on `nova` (daily-driven). Optional leftovers, none blocking:

- **Stage 5 polish — drawer category refresh:** after "Move to category", `MoveToCategory.onClick` calls `launcher.recreate()` (brief flash) because the drawer folder list loads once (`LawnchairAlphabeticalAppsList.observeFolders` uses `observeOnce`). Replace with a lighter in-place refresh: re-query folders + `onCategoriesChanged` + `onAppsUpdated` (or switch `observeFolders` to a live observer that survives).
- **Tab-strip styling:** current strip is functional (plain TextViews, `SurfaceDimColor` bg, white/gray). Could match Material theme colors / active underline, and confirm it looks right in light mode.
- **Backup hardening:** add a WAL `checkpoint()` in `LawnchairBackup.create()` before packing (see Phase 5).
- **Trial rebase:** `git fetch upstream && git rebase upstream/16-dev` on `nova` to confirm the guarded edits replay cleanly. Only 4 core files touched (all commented `// nova fork`): `DeviceProfile.java`, `FolderGridOrganizer.java`, `Folder.java`, `FolderSpringAnimatorSet.kt`. Phase 3 touches zero core files.
- **Push to fork:** `nova` + `upstream-base` tag are **not yet pushed** to `origin` (github.com/andrewramsay/lawnchair). Recommended before/after switching machines.

**Resuming on another machine:** the repo lives in Seafile (`/home/adr/Seafile/personal/mylauncher/lawnchair`), so it should sync including `.git` — but safest is to `git push origin nova upstream-base` from this machine first, then pull on the other. On the new machine you still need per-machine setup: `git submodule update --init --recursive`, a `local.properties` with `sdk.dir=<Android SDK path>`, JDK 21, and a connected device. Build/run + gotchas are documented above. Custom app id `app.lawnchair.nova`.

---

### Step 0 — Setup ☑
Remotes rewired, `nova` branch + `upstream-base` tag, `local.properties`, submodule init. Baseline build **green** (`assembleLawnWithQuickstepNightlyDebug`, 6m28s) → known-good baseline established.

### Phase 1 — Dock & folders (Nova look) ☑ (verified on-device, signed off)
- **1a. Kill the gap under the dock.** ☑ New `nova_dock_gapless_mode` pref (default true) added in `PreferenceManager2.kt`, guarding a new branch in `DeviceProfile.updateHotseatSizes()` phone/else case → `hotseatBarSizePx = hotseatIconSizePx + hotseatBarBottomSpacePx + extraRowsHeight`. Default `config_default_hotseat_mode` → `disabled` (`config.xml`).
- **1b. Seven dock folders.** ☑ `hotseatColumns`/`hotseatColumnsUnfolded` defaults → 7 (`PreferenceManager.kt`). Dock slider already 3..10, no widening needed.
- **1c. Adaptive Nova folder grid** (no hard cap). ☑ Rewrote `FolderGridOrganizer.calculateGridSize()`: 1-2→1 row; 3-4→2×2; 5-6→3×2; 7-8→4×2; 9+→add rows (cols capped at `mMaxCountX`). `folderColumns` default→4 (`PreferenceManager2.kt`), `folderRows` default→4 (`PreferenceManager.kt`) → 4×4=16 single-page capacity.
- **1d. Folder opens adjacent to dock.** ◐ Position ☑: `Folder.centerAboutIcon()` special-cases hotseat folders (`mInfo.container == CONTAINER_HOTSEAT`, gated on `dockGaplessMode`) → opens flush above the dock icon, clamped to screen. Padding/footer shrink ☐ deferred to on-device tuning (pixel work).
- **1e. No labels** in dock (`enableLabelInDock` already false) or folders incl. open. ☑ `showIconLabelsOnHomeScreenFolder` default → hardcoded `false` (home-screen labels kept via separate `showIconLabelsOnHomeScreen`).

**Build state:** Phase 1 complete & signed off on Pixel 8a. Verified: no dock gap (bottom factor 1.1), no dock search bar, dock folder opens flush + dock stays put on open, transparent folder previews, rounded-rect icons, adaptive grid, tightened open-folder (icons 0.72, symmetric padding, 10px inter-icon gutter, small dock→folder gap). Committed on `nova`.

### Phase 2 — Disable unwanted features ☑
**Design change:** dropped the runtime `novaMinimalMode` master toggle in favour of default-flips + build flags (simpler, cleaner; user was fine with this since they won't re-enable individually). Features with their own settings toggle are flipped off by default (still individually re-enablable); the rest use compile-time flags.
- **At-a-Glance / Smartspace** → `config_default_enable_smartspace = false` (kills the "Tap to set up" `OnboardingProvider` card). Keeps its own toggle.
- **App-drawer search bar** → `config_default_hide_app_drawer_search_bar = true`. Keeps its own toggle.
- **Widgets** → `BuildConfigs.WIDGETS_ENABLED = false` (no picker/support). Widgets entry also hidden from the workspace long-press popup (`LauncherOptionsPopup.kt`, gated on `WIDGETS_ENABLED`).
- **Notification dots** → `BuildConfigs.NOTIFICATION_DOTS_ENABLED = false`.
- **Animations** → rely on the OS "Remove animations" setting (Launcher3 animators respect the animator duration scale); no app code.
- Already off from earlier: home rotation, icon packs, dock/home search bar.

### Phase 3 — Swipeable looping category drawer ☑ (daily-driven)
**Approach: isolated Lawnchair-layer, ZERO core Launcher3 edits** (changed from the earlier "extend native tabs" plan — the Personal/Work system is hardwired to 2 tabs across a 1871-line hot file, too rebase-hostile). The drawer container `SearchContainerView` and the list `LawnchairAlphabeticalAppsList` are already Lawnchair-owned, so everything lives there.

Design: each **drawer folder** (existing `FolderService`/`FolderEntry` DB, with one-app-one-group exclusivity) = a category tab; a default "Apps" tab shows uncategorized apps. New pref `nova_drawer_category_tabs` (settings toggle in App Drawer prefs). Categories managed via existing App Drawer Folders settings.

Files (all Lawnchair):
- `LawnchairAlphabeticalAppsList.kt` — `categoryTabsEnabled`, `currentCategoryIndex`, `categoryTitles`, `setCurrentCategory()` (wraps → looping), `onCategoriesChanged` callback; `addAppsWithSections` filters to the current category (flat A-Z, no inline folders); default tab = apps not in any folder.
- `views/SearchContainerView.kt` — hosts a top overlay tab strip (HorizontalScrollView of tabs) when mode on. Tap or horizontal fling → `switchCategory` (looping + scroll-to-top). The fling `GestureDetector` is fed from `dispatchTouchEvent` (not `onInterceptTouchEvent`, which gets cut off when the RecyclerView calls `requestDisallowInterceptTouchEvent` → inconsistent flings). Velocity threshold is the `drawerCategorySwipeThreshold` pref (settings slider, px/s). Opaque strip bg (`SurfaceDimColor`) so the list scrolls under it; `setPadding` override caps the drawer's wasted top padding to `insets.top + 8dp` (re-applied in `setInsets` once the real inset is known — else the strip tucks under the status bar).
- `PreferenceManager2.kt` — `drawerCategoryTabs` pref. `AppDrawerPreferences.kt` — toggle + link to App Drawer Folders. strings: `nova_category_tabs_*`.

Stages: (1) pref + filter ☑, (2) tab strip UI ☑, (3) swipe-to-switch + looping ☑, (4) long-press "Move to category" ☑, (5) polish ☐.

Stage 4: `LawnchairShortcut.MOVE_TO_CATEGORY` (registered in `LawnchairLauncher.getSupportedShortcuts`, shown only when category tabs on) → AlertDialog of "None (Apps)" + categories → writes to `FolderService` (exclusive: removes the app's key from all folders, adds to target) → `launcher.recreate()` to refresh (drawer folder list loads once via observeOnce, so recreate is the simple reliable refresh — revisit for a lighter reload if the flash annoys).

Category apps are sorted alphabetically by label (folders store add-order). Stages 1–3 committed as `8c8bf291ee`; Stage 4 + sort pending commit.

Extend native Personal/Work paged tabs to N categories. Category data = existing Drawer Folders Room DB (`data/folder/`, already has one-app-one-group exclusivity). Clone `WorkProfileManager` per category; N dynamic tab buttons in `PersonalWorkSlidingTabStrip`; add looping to `AllAppsPagedView`; `shouldShowTabs()` true when categories exist. Assignment = new long-press `SystemShortcut` in `LawnchairShortcut.kt` (clone `Customize`). Uncategorized → default "Apps" tab.

### Phase 4 — Misc defaults ☑
`doubleTapGestureHandler` default → `OpenAppDrawer` (double-tap home opens drawer). Wallpaper setting already exists in Lawnchair.

### Phase 5 — Backup / restore ☑ (restore-twice bug fixed)
Existing backup (`backup/LawnchairBackup.kt`, `getFiles()`) already packs the DataStore file and the Room `AppDatabase` (both named `"preferences"`) → custom prefs + category assignments covered **for free**, as long as we reuse the existing DataStore and AppDatabase (don't create new ones). Verified round-trip debug→release (nova) on 2026-07-20: dock/folder layout + prefs restore correctly.

**Fixed — restore-applies-only-on-second-run:** root cause was `ModelDbController`'s persisted `EMPTY_DATABASE_CREATED` pref flag (unrelated to the db file itself) being stale-true from earlier in the install's life. `LawnchairBackup.restore()` rewrites the db file but never touched that flag, so the first post-restore cold start's `shouldResetDb()` saw the stale flag and wiped the freshly-restored db back to the default layout — `loadDefaultFavoritesIfNecessary()` clears the flag as a side effect of that reseed, which is why a second restore attempt then worked. Reproduces on stock upstream `16-dev` too — worth reporting upstream. Fix: `LawnchairBackup.restore()` now calls `dbController.clearEmptyDbFlag()` after writing the restored db into place (`lawnchair/src/app/lawnchair/backup/LawnchairBackup.kt`).

Optional robustness fix (not yet done): add a WAL `checkpoint()` in `LawnchairBackup.create()` before packing so freshly-changed data is flushed.

## Custom preferences added by this fork

_(keep this list current as prefs are added)_

- `nova_dock_gapless_mode` (bool, default true, `PreferenceManager2`) — (1) dock sits flush above nav bar (no QSB gap), (2) dock folders open flush above the dock, (3) suppresses the workspace/hotseat scale-down when a folder opens (dock stays put; dim scrim kept).

### BuildConfigs flags added by this fork
- `DEEP_SHORTCUTS_ENABLED = true` (`lawnchair/src/com/android/launcher3/BuildConfigs.java`) — upstream ties deep shortcuts (pinned app shortcuts, e.g. Vanadium "Add to Home screen", and the long-press "shortcuts" popup) to `WIDGETS_ENABLED` (Go-edition assumption that no widgets means no shortcuts either). We only want widgets off, so this decouples them. Swapped in at the 4 real gate sites: `ActivityContext.startActivitySafely` (was silently no-op'ing the launch — this was the actual bug), `ShortcutUtil.supportsDeepShortcuts`, `ShortcutRequest` (query gating), `BaseLauncherBinder.bindDeepShortcuts`. `WidgetsModel.java` was NOT touched — its "shortcuts" are legacy `ShortcutConfigActivityInfo` widget-picker entries, a different and unrelated API.

### Changed upstream defaults (reversible via settings)
- `config_default_hotseat_mode`: `lawnchair` → `disabled` (no dock search bar).
- `showIconLabelsOnHomeScreenFolder`: default → `false` (label-less folders; home-screen labels unaffected).
- `hotseatColumns` / `hotseatColumnsUnfolded`: → 7.
- `folderColumns`: → 4 · `folderRows`: → 4 (adaptive grid up to 4×4=16 single-page).
- `config_default_icon_shape`: `system` → `roundedSquare` (Nova-style rounded-rect icons).
- `config_default_folder_preview_background_opacity`: `1.0` → `0.0` (transparent closed-folder icon bg).
- `config_default_hotseat_bottom_factor`: `1.0` → `1.1` (Nova-matched gap above nav bar; live-tunable via Dock slider).
- `config_default_folder_background_opacity`: `1.0` → `0.6` (translucent open-folder panel).
- `config_default_enable_smartspace`: `true` → `false` (no At-a-Glance).
- `config_default_hide_app_drawer_search_bar`: `false` → `true` (no drawer search).
- `BuildConfigs.WIDGETS_ENABLED`: `true` → `false` · `BuildConfigs.NOTIFICATION_DOTS_ENABLED`: `true` → `false`.

### Core Launcher3 files touched (watch on rebase)
- `DeviceProfile.java` — `updateHotseatSizes()` gapless branch.
- `FolderGridOrganizer.java` — `calculateGridSize()` Nova mapping.
- `Folder.java` — `centerAboutIcon()` hotseat-folder positioning (+2 imports).
- `FolderSpringAnimatorSet.kt` — `addScrimAnimators()` gate workspace/hotseat scale on `dockGaplessMode` (+2 imports).
- `DeviceProfile.java` — `applyNovaFolderTightening()` (icons 0.72, cellW 0.72, cellH=1.2×icon, top pad 0.25, footer=top for symmetric edges, inter-cell gutter = intra-cell gap → doubles inter-icon spacing), called from BOTH the responsive branch and the end of `updateFolderCellSize()` (device uses the non-responsive path). Constants tunable there.
- `Folder.java` — `NOVA_DOCK_FOLDER_GAP_DP=16`: dock folder nudged down toward the dock on open (in `centerAboutIcon`).
- `ActivityContext.java` — `startActivitySafely()` gate on shortcut launch: `WIDGETS_ENABLED` → `DEEP_SHORTCUTS_ENABLED` (+1 import).
- `ShortcutUtil.java` — `supportsDeepShortcuts()`: `WIDGETS_ENABLED` → `DEEP_SHORTCUTS_ENABLED` (+1 import).
- `ShortcutRequest.java` — all query-gating checks: `WIDGETS_ENABLED` → `DEEP_SHORTCUTS_ENABLED` (+1 import).
- `BaseLauncherBinder.java` — `bindDeepShortcuts()` only (not `bindWidgets()`): `WIDGETS_ENABLED` → `DEEP_SHORTCUTS_ENABLED` (+1 import).

### Deferred / decided-against
- **Dock icon sizing (80%)**: skipped — Launcher3 renders hotseat icons at the shared workspace `iconSizePx` (no `DISPLAY_HOTSEAT`), and dock folder previews use another path; a dock-only size needs a new hotseat icon-size path. User opted to live without it.
