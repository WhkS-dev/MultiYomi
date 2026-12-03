# Multiyomi – working notes

Personal fork of Aniyomi (upstream remote `upstream` = aniyomiorg/aniyomi, base 0.18.2.1)
that adds novels via LNReader-format JS plugins. Not for distribution.

## Environment (Windows PC)
- Build: `.\gradlew.bat :app:assembleDebug` (JAVA_HOME = Android Studio `jbr`, set with setx).
- Use a normal (non-admin) PowerShell. npm via `npm.cmd` if script policy blocks `npm`.
- Novel engine test: `.\gradlew.bat :source-novel:testDebugUnitTest --tests "*NovelPluginSmokeTest*"`.
- `reference/` (IReader, lnreader-plugins, FlexibleAdapter clones) and `_template_backup/` are git-ignored.

## Done
1. Rebrand: app name Multiyomi, applicationId `app.multiyomi` (debug `.dev`).
   buildSrc `Commands.kt`: git commands fall back instead of failing.
2. `:source-novel` module (package `multiyomi.novel.source`): runs LNReader plugins in QuickJS (quickjs-kt).
   - `src/main/resources/multiyomi/novel/`: `prelude.js` (console, timers, atob, TextEncoder) → `runtime.js`
     (bundled cheerio/htmlparser2/domhandler/dayjs/@noble aes; rebuild with `npm.cmd install; npm.cmd run build`
     in `source-novel/js`) → `bootstrap.js` (URL, Headers, FormData, fetch, `@libs/*`, require()).
   - `JsNovelPlugin` (popular/search/parseNovel/parsePage/parseChapter/resolveUrl), `HostFetch` (OkHttp bridge),
     `NovelPluginRepository` (repo index + download). Official repo constant `LNREADER_REPO`.
   - Smoke test passes live with `novelbin`. `novelhall` dropped (site redirects; plugin outdated). No FastNovel plugin exists.
3. `NovelDatabase` (`data/src/main/sqldelightnovel/datanovel/*.sq`, generated classes in package `datanovel`,
   DB class `multiyomi.novel.data.NovelDatabase`, file `multiyomi.noveldb`): novels, novel_chapters (read progress),
   novel_history, novel_categories/novels_categories, novel_repos, novel_plugins. Wired in `AppModule`.
4. `app/src/main/java/multiyomi/novel/NovelPluginManager.kt`: repos, fetchAvailable, install (test-loads first)/
   update/uninstall, lazy per-plugin QuickJS instances, prefs-backed plugin storage. Singleton in `AppModule`.
5. Vendored to fix build: `third-party/flexible-adapter` (JitPack copy unavailable) and
   `third-party/maven` patched quickjs-kt-android `1.0.9-multiyomi` (native lib renamed libquickkt.so to avoid clash
   with app.cash quickjs used by anime extensions). See READMEs/NOTICE there.

6. Browse → Novels tab (`app/src/main/java/multiyomi/novel/ui/`), added last in `BrowseTab` so the
   index-based tab logic is untouched; title string `MR.strings.label_novels`, other UI text is plain English.
   - `NovelsTab.kt` + `NovelPluginsScreenModel.kt`: installed list (update / disable / uninstall menu, Update all,
     badge with update count), available list with name/language filter, one-tap LNReader repo when empty.
   - `NovelReposScreen.kt`: list/add/remove repos (add checks the index first).
   - `NovelSourceScreen.kt`: Popular / Latest chips, toolbar search, endless grid (dedupes repeated pages),
     globe icon opens the site. Tapping a novel opens it in WebView for now (step 4 replaces this).
   - Written but NOT yet compiled or tried on a device.

7. Navigation reflow (not yet compiled):
   - Bottom bar (`NavStyle.tabs`): Novels, Manga, Anime, Updates, Browse (History goes to More with the default
     nav style; the other Aniyomi nav styles still work). More is no longer a tab.
   - ☰ (top right, after the other actions) opens More as a page: `multiyomi/ui/HomeMenu.kt` `LocalHomeMenuAction`, provided by
     `HomeScreen` around tab content and drawn by `AppBar` when there is no back button.
   - More page (`MoreScreen`/`MoreTab`): top bar with back, new Novel plugins / Novel repositories entries.
     `NavStyle.moreTitleRes` replaces `moreTab.options.title` (tab options need LocalTabNavigator, absent on a page).
   - `NovelLibraryTab` (favorites from `novels`, empty state links to Browse → Novels); `StartScreen.NOVELS` added.
   - `HomeScreen.Tab.Browse(toNovels = true)` / `BrowseTab.showNovels()` jump to the Novels browse tab.
8. Browse, search and languages (not yet compiled):
   - Browse tab order: Novel / Manga / Anime sources, Novel / Manga / Anime extensions, Migrate manga / anime.
     Indices are the `TAB_*` constants in `BrowseTab`. `TabContent.searchQuery/onChangeSearchQuery` lets a tab
     own its toolbar search (the old `currentPage % 2` pairing is only a fallback now).
   - Novels split into `novelSourcesTab` / `novelExtensionsTab` (`NovelsTab.kt`), sharing `NovelPluginsScreenModel`.
   - Language order everywhere: English, Multi, then the rest by name (`LocaleHelper.comparator`).
   - Language filter: Aniyomi's shared `source_languages` pref. `multiyomi/ui/ExtensionLanguagesScreen.kt`
     lists anime + manga + novel languages; opened from Settings → Browse and each extensions tab's Filter.
     Novel `lang` names map to codes in `multiyomi/novel/NovelLanguages.kt`. Installed plugins are never hidden
     in the extensions tab; the sources tab only shows shown languages.
   - `multiyomi/ui/LibrarySearchBar.kt` under the title of all three library tabs (replaces the toolbar search
     icon there via `LibraryToolbar(searchBar = …)`): filters the library, or with "Global" on, Enter opens
     Global{Manga,Anime,Novel}SearchScreen. `GlobalNovelSearchScreen` searches enabled plugins, 4 at a time.

9. Updates tab (not yet built): order Novels, Anime, Manga (as asked; Browse/bottom bar are Novel, Manga, Anime).
   - `multiyomi/ui/UpdateGroups.kt`: groups per-chapter updates into one row per title per day ("3 new chapters",
     unread badge). Pref `multiyomi_updates_group_by_title` (default on), toggled from each tab's overflow menu.
     Manga/Anime screens got `groupByTitle` + `onClickTitle` params; tapping a title opens the entry.
   - Novels: `NovelUpdatesTab.kt` + query `getRecentUpdates` (chapters with date_fetch > date_added).
     `multiyomi/novel/NovelLibraryUpdater.kt` checks library novels (3 at a time, in-app only, no WorkManager yet);
     a novel's first sync dates its chapters at date_added so they don't count as new. Paged plugins: page 1 + last page.

10. Novel details + reader + downloads (built and running on device per user, 2026-12-03):
   - `multiyomi/novel/ui/NovelScreen.kt` (+ `NovelScreenModel.kt`): opened from browse, global search, library
     and updates (WebView only via the globe button). Header, Add to library, chapter list reusing Aniyomi's
     `MangaChapterListItem` with the manga chapter swipe settings (same start/end swap as `MangaScreenModel`),
     long-press selection with bottom bar, sort toggle (chapter_flags bit 0), download menu, Start/Continue FAB.
   - `NovelChapterSync.kt`: shared sync used by the screen (all pages) and `NovelLibraryUpdater` (first + last
     page; partial syncs only insert new chapters after the known ones).
   - `NovelDownloadManager.kt`: chapter HTML in `files/novel_downloads/<novelId>/<chapterId>.html`, one at a time.
   - `NovelReaderScreen.kt`: WebView reader, scripts stripped with Jsoup, saves scroll progress (debounced) and
     history, prev/next chapter, font size pref `multiyomi_reader_font_size`.

11. Batch from 2026-11-29 (built and running):
   - Reader rewrite: `NovelReaderSettings.kt` (all options as JSON in pref `multiyomi_reader_settings`: themes incl.
     custom colours, font, size, line/paragraph spacing, margins, alignment, scroll/page-flip, full screen, keep
     screen on, volume keys, corner progress). `NovelReaderScreen.kt`: bars overlay (tap middle), Aa bottom sheet,
     progress slider, page-flip via CSS columns + JS `turn()/seek()`, chapter "X of Y".
   - Migrate: `multiyomi/ui/MigrateTab.kt` replaces the two Aniyomi migrate tabs (chips Novels/Manga/Anime, pref
     `multiyomi_migrate_types`). Manga/anime rows open Aniyomi's MigrateManga/AnimeScreen (one entry at a time).
     Novels: `NovelMigrateScreen.kt` (multi-select, target plugin, auto match + Change, options) and
     `NovelMigrator.kt` (copies read by chapter number or order, bookmarks, progress, history, categories).
   - Backups: `multiyomi/novel/backup/` NovelBackupManager (.mynovel gzipped JSON: novels, chapters state, history,
     categories, repos, plugins with reinstall) and LNReaderImporter (LNReader .zip). Screen `NovelBackupScreen`
     from More → "Novel backup & import". Novels are NOT in Aniyomi's .tachibk yet.
   - Source check: `NovelSourceHealth.kt` (prefs `multiyomi_novel_source_health`, `multiyomi_hidden_novel_sources`,
     `multiyomi_auto_hide_broken_sources`). Extensions tab: Check all (summary dialog, hide not working), per plugin
     Check now / Hide; available plugins: Test (loads without installing). Sources tab hides hidden ones.
   - No novel DB schema changes since version 1 (only new queries), so no migration file needed yet.

12. 2026-11-30 (built and running):
   - Downloads page (`DownloadsTab.kt` Content rewritten): pref `multiyomi_downloads_split` (default split view:
     Novels/Manga/Anime thirds, expand button per section; or tabs in that order). `multiyomi/ui/NovelDownloadQueue.kt`.
     NovelDownloadManager gained items/pause/resume/retryFailed/cancelAll; enqueue takes titles.
   - Reopen last tab: `HomeScreen.resumeLastTab` (pref `multiyomi_resume_last_tab`, default on) + `multiyomi_last_tab`;
     switch in Settings → Appearance under Start screen.
   - Reader modes: `ReaderMode` Webnovel (default) / Paged / Scroll. Settings page: More → Novel reader settings
     (`NovelReaderSettingsScreen`). The infinite-scroll mode was removed on 2026-12-01 (it was a misunderstanding).
13. 2026-12-01 (not yet compiled): Webnovel mode = Webnovel app style. One chapter per page with a hard stop: end block
   ("End of chapter", round ↓ button, next chapter name; "You're all caught up" on the last one). Tap ↓, or pull up
   past the end (110px, no on-screen text since 2026-12-01), opens the next chapter; pulling down at the very top opens
   the previous one. All in `buildPage()` JS; `ReaderState.Ready` has previousName/nextName instead of rootChapterId.
   Saved settings with mode "Continuous" fall back to Webnovel (NovelJson coerces unknown enum values).

14. 2026-12-03 (not yet compiled): novel library covers get Aniyomi's badges (top-left): downloaded count
   (`DownloadsBadge`, tertiary colour) and unread count (`UnviewedBadge`, primary). Query `getLibrary` in novels.sq
   (favourites + totalCount/unreadCount); `NovelCard(badges = …)` overlays a `BadgeGroup`.

15. 2026-12-03 (not yet compiled): three cover badges on all libraries, left to right: total (`TotalBadge`,
   inverseSurface colour, pref `display_total_badge` default on), downloaded (`display_download_badge`, default now on),
   unread (`display_unread_badge`). Switches: each library's display menu (manga/anime "Total chapters/episodes"
   checkbox) and Settings → Library → "Cover badges"; novels follow the same prefs. TotalBadge reads its pref itself.

16. 2026-12-03 (not yet compiled): background novel updates. `multiyomi/novel/NovelLibraryUpdateJob.kt` (WorkManager,
   tags NovelLibraryUpdate-auto/-manual) uses Aniyomi's library update interval + device restrictions; scheduled from
   App.onCreate, Settings → Library (interval/restrictions) and PreferenceRestorer. Progress notification id -1101,
   "N new novel chapters" notification id -1301 (opens Updates). `NovelLibraryUpdater` is now the engine:
   `run(onProgress)` → `NovelLibraryUpdateSummary`; `start(context)` enqueues the manual job (Updates → Novels refresh).

## Next
- Git: work is on branch `multiyomi`, pushed to origin = github.com/WhkS-dev/MultiYomi (upstream = aniyomiorg).
  Commit as WhkS-dev <267636155+WhkS-dev@users.noreply.github.com>. Push from the user's PowerShell (no GitHub
  login in the agent workspace). `.aar/.so/.apk` are binary in .gitattributes; `app/preview/` is ignored.
- 1. Build: items 13-16 not built yet (10-12 run fine on device per user).
  `.\gradlew.bat :app:assembleDebug *> build\compile.log` and fix what it reports.
- 2. Device check: add LNReader repo, install novelbin, browse, add a novel to the library, read a few chapters
  (Webnovel stop + next button), updates, downloads, badges. Confirms both QuickJS libs load side by side.
- 3. Then, roughly in order: novels inside Aniyomi's .tachibk backup; covers that need a Referer (plugin `imageRequestInit`); plugin filters UI;
  Webnovel-style home screen. On hold: paste-URL extension creator.

## Gotchas learned
- SQLDelight `.sq` files using `AS Boolean` need `import kotlin.Boolean;` at the top.
- OkHttp only auto-decompresses if it added Accept-Encoding itself, so HostFetch strips that header.
