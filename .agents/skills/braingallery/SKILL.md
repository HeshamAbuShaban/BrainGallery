---
name: braingallery
description: Project router for BrainGallery — the offline Android video gallery in this repo. Use for ANY work in this project: it routes tasks and symptoms to the right files, states the non-negotiable conventions (no network, Hilt, glass kit as design system, JSON settings in Room), and maps the domain vocabulary (L0/L1a/L1b, MemoryDoc, FeedTuning).
---

# BrainGallery — project router

One-sentence identity: **a private, offline Android gallery that indexes the
phone's videos into "Memory Documents" (people, events, duplicates, buried
gems) and serves them through a For You reel, organize surfaces and search.**
No account, no network (the manifest has no INTERNET permission), everything
on-device.

## Non-negotiables

1. **No network. Ever.** No INTERNET permission, no analytics, no CDN. Any
   change that phones home is a bug.
2. **Hilt for DI** (`di/AppModule.kt`), not Koin. `hiltViewModel()` at Root
   composables only.
3. **`ui/glass` is the design system.** Screens use `Modifier.glass(shape,
   Glass.onDark(Accent))` — layered translucency, not blur. Do not convert
   glass surfaces to stock M3, and do not add blur (contrast guarantee lives in
   `ui/glass/README.md`).
4. **Settings are one JSON blob** (`EngineSettings.toJson()`) in Room table
   `app_kv`, key `"engine.settings"`, via `SettingsStore`. Evolution rule:
   `fromJson` must read every field with `opt*(field, default)` so old blobs
   load forever; never bump a schema, only add fields. Feed weights live in
   `EngineSettings.tuning: FeedTuning` — presets in `FeedTuning.PRESETS` are
   snapshots copied into settings on pick; `mood == "Custom"` means the sliders
   own the truth.
5. **Ranking must be tunable and explainable.** `FeedComposer` has zero hidden
   constants — every contribution is `number * FeedTuning weight`, and every
   `FeedItem` carries a human `reason`. If you add a signal, add a weight, a
   Tune-tab slider, a reason phrase, and a test.
6. **Tests guard the pure logic** (`domain/engine/*`, `FeedComposer`). See
   `app/src/test/.../FeedComposerTest.kt` for the pattern: break vectors, one
   angle per test, seeded `Random`.
7. **The indexer is a foreground service**, not WorkManager. `BrainScanService`
   + `RescheduleReceiver` (AlarmManager re-kick for OEM cleaner-killed runs).

## Symptom → where to look

| Symptom / task | First files |
|---|---|
| Feed ranks wrong, "same clips every session" | `domain/engine/FeedComposer.kt` (bands + shuffle + explore + diversity window + fatigue), `domain/engine/ReelMemory.kt` (app_kv `reel.memory`: served ids persist across launches, 6 h fresh window, 30-day horizon), `FeedTuning` in `domain/EngineSettings.kt` (`fatigueWeight` has a Tune slider), learned taste in `domain/engine/TasteProfile.kt` (app_kv `taste.profile`; `withRejections` folds not-interested into evidence), tests in `app/src/test/.../` |
| People over-merged (one cluster holds everyone) | `engine/Identity.kt` `PersonRepairer` + `planClusterSplit` (recursive two-means, accepted only when centroid cosine AND mean cross-similarity both say different people), `PersonConsolidator.consolidate` (`planMerges`: mutual-best, one merge per person per run), tests `IdentitySplitTest` / `IdentityMatchTest` |
| Select / move / favorite / delete media | `domain/library/` (`MediaRef`, `LibraryCommand`, `CommandResult`) and `data/library/LibraryCommandExecutor.kt` — one verb model: typed refs, desired state, per-item outcomes in one Room transaction. Delete is still a separate saga (MediaStore IntentSender), never inside that transaction |
| Mirror groups to real storage | `data/portability/GroupMirror.kt` (SAF tree, copy-only) + `MirrorNames` (pure naming rules, pinned in `MirrorNamesTest`) + the hub overflow in `ui/organize/OrganizeScreen.kt` |
| Feed settings UI | `ui/tune/TuneScreen.kt` (presets + weights), `ui/organize/BrainScreen.kt` (engine switches) |
| Scan misses videos / stuck | `data/scan/MediaScanner.kt`, `data/service/BrainScanService.kt`, `BrainGalleryApp.kt` (ContentObserver, 8 s debounce) |
| People wrong (merge/split/naming) | `engine/Identity.kt` (PersonMatcher, PersonConsolidator, PersonRepairer, SplitDetector, NameSuggester), naming rules in `engine/PersonNaming.kt` (pure, tests `PersonNamingTest`), thresholds in `EngineSettings` (matchSim, mergeSim, splitSensitivity). Corrections are learned: `persons.splitSilenced` silences split warnings, `identity_lessons` forbids re-adopting split-out videos. |
| Duplicates wrong | `engine/DuplicateFinder.kt`, `engine/ClusterMath.kt` (dHash hamming ≤ 6) |
| Glass looks broken / contrast | `ui/glass/Glass.kt` + `ui/glass/README.md`, accent via `ui/theme/Theme.kt` `AccentHolder` |
| Search weak | `engine/MemoryDoc.kt` + `MemoryDocBuilder.kt`, `ui/organize/SearchScreen.kt` |
| "Shazam for my library" (Content ID) | Pure matcher `engine/ContentId.kt` (tests `ContentIdTest`, keeper bar ≤ 6), fingerprinting `data/brain/ContentHasher.kt`, verdict/launcher in `SearchScreen.kt` + `SearchViewModel.identify` |
| Voice/prosody nonsense | `data/brain/AudioProbe.kt` (fixed in 406f5cd), gated by `prosodyEnabled` |
| Transcripts missing/garbage | `data/brain/Transcriber.kt` (on-device `SpeechRecognizer` + `EXTRA_AUDIO_SOURCE` from a file descriptor; availability = API 33+ AND engine installed), shaping `engine/TranscriptShaper.kt` (tests `TranscriptShaperTest`), queue in `VideoDao.transcriptPending` (one attempt ever), service phase `transcripts` |
| Export/import bundle | `data/portability/MemoryBundle.kt` — export and import both have UI (Brain screen); a wiped device was verified to reconstruct itself |
| Adding a new screen | Today: hand-rolled tabs in `MainActivity.kt` `Root()`. Planned: NavHost per `.agents/skills/android-navigation` + `docs/ROADMAP.md` |

## Vocabulary

- **L0** filename/folder + ontology pass · **L1a** frames, dHash, sharpness,
  faces, MobileFaceNet vectors · **L1b** ML Kit labels (budgeted queue) ·
  **prosody** audio delivery tags · **transcripts** the words a clip says,
  on-device (one attempt ever, shaped by `TranscriptShaper` at write time) ·
  **MemoryDoc** searchable per-video document ·
  **buried gem** > 180 d, unwatched, junk < 0.4 · **junkScore** clutter score,
  ≥ `junkCut` (0.85) never enters the reel.
- Room db `BrainDatabase` v13: `videos` (+ `attention`, `transcript`,
  `transcriptTried`), `watch_events`, `persons` (+ `splitSilenced`),
  `face_vectors`, `not_interested`, `semantic_vectors` (reserved, unwritten),
  `app_kv` (settings blob, `taste.profile`, `taste.cursor`, `reel.memory`),
  `group_overrides`, `selection` (typed: `mediaType` + `mediaId`), `photos`
  (+ `animated`, `+ phash`), `identity_lessons`, and FTS `video_fts`/`photo_fts`
  (search index, deliberately outside Room's schema check).
  Migrations in `data/local/Migrations.kt`. v10→v11 is frozen (a flashed
  APK already carries it); `MIGRATION_11_12` holds the Nov-5 columns, and
  `MIGRATION_12_13` makes selection typed (a photo and a video can be picked
  together and never collide on id).

## Build & verify

```bash
./gradlew :app:compileDebugKotlin     # fast correctness gate
./gradlew :app:testDebugUnitTest      # ranking and pure-logic tests
./gradlew :app:assembleDebug          # full apk (arm64-v8a only)
./gradlew :app:assembleRelease        # before pushing: release compiles
                                     # every file; an up-to-date debug
                                     # build can hide an error for months
```

Device checks via the `android-cli` skill (`android run`, `android screen`).
