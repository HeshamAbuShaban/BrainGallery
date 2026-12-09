# BrainGallery — your device remembers for you

> Every phone holds thousands of videos nobody ever rewatches — buried memories,
> duplicated clips, moments you half-remember but can never find. Cloud galleries
> solve this by uploading your life to someone else's computer. **BrainGallery is
> the opposite bet: a private, on-device brain that understands your library and
> retrieves what you need before you finish wanting it.**

No account. No network calls. No tracking. Your videos never leave your pocket.

---

## The idea in one paragraph

You don't remember videos the way filesystems store them. You remember ***who*
was there, *what* was happening, *where* and *when* it was, *what was said*.**
BrainGallery's indexer compiles exactly that — one **Memory Document** per video —
then organizes, deduplicates, and surfaces your library around it: *People*,
*Events*, *Buried gems*, *Duplicates worth deleting*, and a feed that learns what
you actually finish watching. One found clip pulls its siblings. Hours of diving
become one query.

## What it does

| Capability | How |
|---|---|
| **People** | On-device face detection + MobileFaceNet identity embeddings, clustered by max-similarity into named people. Smiles ranked first. Every person gets a distinct stable label ("Person N") until a real name is known. |
| **Identity you can correct** | Multi-vector per person, an ambiguity gate that asks instead of guessing, bimodality detection ("might be two people"), plus merge / split / rename — and your corrections stick: a dismissed warning and a split-out clip are *remembered*, so the engine never quietly undoes you. Fragmentation is repaired in one bounded pass (strongest pairs first, one merge per person per run, never a chain), and a cluster that swallowed everyone is split back by evidence, round after round inside one run until nothing more is provable. |
| **Names from context** | Folder and filename tokens shared across a person's clips propose a real name. Folder words outrank file words, a single clip can never name someone, and container words, dates, animals, objects and insults are refused outright — an Arabic name is folded only for matching and shown in its own spelling. |
| **Duplicates** | dHash fingerprints + Brenner sharpness + keeper rules (sharpest → highest-res → most-watched). One tap frees the megabytes, with system consent. |
| **Events** | Bursts of clips clustered globally by time — a trip shot on Camera and forwarded through WhatsApp is one event, not two. A quiet gap (12 h) or a 3-day span ends a burst, so a steady stream can never chain into one endless "event". |
| **Nostalgia** | Buried gems (unseen 6+ months) and On-this-day surfacing. |
| **Search** | Who/what/where/when-aware; FTS4 index over videos *and* photos, sanitized prefix queries (unicode-safe), a real name routes straight to that person's library. And it can search *words said out loud*: where the phone ships its own speech engine, clips are transcribed on-device (no mic permission, nothing leaves). Narrowing lenses chip in on top of the query — this week/month/year, and the categories and folders the library is actually made of; the grid groups by the persons hand-named over their frames. |
| **Content ID** | Shazam, but for your own library: someone sends you a clip, you pick it, the brain fingerprints its frames and answers "this is your clip in *Bookmarks*, Mar 12" — or honestly, "new to you". No description possible or needed. |
| **GIFs, WebP** | Animated files land in the photo shelf as stills and *play* when opened — platform decode, no network, no extra artifact. |
| **More like this, for stills** | The photo viewer now grows the rail the player has had: same folder around the same week, shared category and tags, a close dHash fingerprint, animated frames sticking together — and the same shelf nearest in time as the last resort, so even an unread photo gets a neighbourhood. |
| **For You feed** | Completion-weighted, people-aware, explore-gated, diversity-capped (one person or folder can't own a window), and it learns your taste from what you actually finish (decaying, evidence-honest, tunable). It remembers what it served *between launches* and charges a fading fatigue cost for mere exposure, so the same clips stop reopening every session. Every card explains *why* it ranked. |
| **Tune tab** | The ranking is yours: presets (Nostalgic, Hype, Calm, Funny) plus the raw weights behind them — finish rate, fresh finds, people, memories, energy, your taste, reel length, replay demotion, shown-lately fatigue, variety, surprise. No hidden constants. |
| **Watch anywhere** | Any thumbnail opens a spotlight player with a More-like-this rail. In the reel, hold the video to hurry it at double speed, and wide clips are letterboxed instead of cropped. The spotlight can rotate into landscape on request and gives the orientation back when it closes. |
| **Look closer** | The photo viewer keeps its info panel and neighbours rail, and now the still itself swipes: left for the next neighbour, right for the previous, so a set of related photos walks like one. Long-press a still in the grid to add it to the shared selection, where the same bar as videos offers the same verbs. |
| **Not interested** | Actually works and keeps working: it suppresses that clip *and its near-duplicates*, leaves the running reel immediately, and teaches the taste blend against its kind (category, person, folder) so siblings sink too. It travels with your data. |
| **Portability** | Your human layer (names, favourites, history, taught lessons) exports as one file. Wiping the app costs you nothing that matters. If you want the app's grouping outside the app, **mirror groups to storage**: pick a folder and every shelf is copied into real folders (copy-only, resumable, never moves or deletes). |

## The brain: cascade ordered by cost, not importance

```
MediaStore scan ──▶ mark & sweep
                        │
                        ▼
                   L0  instant (<5ms: filename, folder, duration)
                        │  confident? ──▶ done
                        ▼
                   L1a perceptual — UNBUDGETED, every video
                        dHash · sharpness · faces/smiles · identity vectors
                        no ML model inference
                        │  document empty? ──▶ queue
                        ▼
                   L1b semantic — BUDGETED, expected-value ordered
                        ML Kit labels on the highest-value unknowns
                        ▼
                   identity maintenance (incremental, max-similarity)
                   one-pass consolidation · swallowed-cluster repair
                   split detection · name suggestions
```

Gating cheap perceptual work behind expensive model inference was the original
mistake. Now the expensive stage is the only rationed one, so **duplicate
detection and identity are complete on the first pass**.

## Storage philosophy

Models are the real megabytes, so a model ships **iff it fills a human-memory
key**. Bundled today: face detection, image labeling, MobileFaceNet. Designed
into the schema but deliberately deferred: semantic text embeddings. Speech
transcription shipped without a bundled model: it uses the phone's own
on-device engine, fed from a file descriptor (never the microphone).
Video files themselves are never copied or re-encoded; the optional group
mirror copies them only where you point it.

Builds are filtered to **arm64-v8a** — the target phone's ABI. A universal APK
shipped four copies of the native libraries; the x86 pair exists only for
emulators.

## Architecture

```
app/src/main/java/com/brain/gallery/
├── data/
│   ├── scan/      MediaStore scanner (delta rescan, scoped-storage safe)
│   ├── brain/     L0 / L1a / L1b analyzers (sensors)
│   ├── vision/    dHash, Brenner sharpness, faces, identity embeddings, frames
│   ├── service/   Foreground indexer (VLC-style, progress notification)
│   ├── library/   The one library-verb executor (favorite, shelf, album,
│   │              person, hide): typed refs, desired state, per-item
│   │              outcomes inside one Room transaction
│   ├── portability/ MemoryBundle export/import · GroupMirror (SAF, copy-only)
│   └── local/     Room: videos, photos, watch events, persons, face vectors
├── engine/        Portable core: ClusterMath, DuplicateFinder, SimilarFinder,
│                  MemoryDoc, Identity, Spherical. Pure logic, zero Android
│                  imports, shaped for a future Rust port (UniFFI).
│                  ML sensors stay platform-native. Permanently.
├── domain/
│   ├── organize/  Smart-group builder (People, Events, Gems, Duplicates…)
│   ├── library/   MediaRef · LibraryCommand · per-item CommandResult
│   └── engine/    Feed composer · reel memory · taste profile
└── ui/
    ├── organize/  Library, groups, search, spotlight, Brain screen
    ├── feed/      Vertical reels (single shared ExoPlayer)
    ├── tune/      For You presets + the ranking weights, as sliders
    ├── glass/     The design system: layered-translucency chrome & widgets,
    │              plus the shared press language (GlassPress)
    ├── components/Thumbnails, action sheets, animated hearts, hero transitions
    └── theme/     Colour, type, motion tokens
```

The UI is RTL-ready (`supportsRtl`, start/end geometry, a direction-aware nav
pill) and its strings live in `res/values/strings.xml`; an Arabic `values-ar`
is a translation away, not a refactor away.

Working docs: [`docs/DESIGN-RESEARCH.md`](docs/DESIGN-RESEARCH.md) (the UI
direction) and [`docs/ROADMAP.md`](docs/ROADMAP.md) (the restructuring plan —
navigation, feature completion, file-type expansion).

## Build

```bash
git clone https://github.com/HeshamAbuShaban/BrainGallery.git
cd BrainGallery
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest   # the pure logic, pinned
```

No SDK handy? Every push to `main` builds on GitHub Actions and runs the unit
tests as part of the same gate — grab `brain-gallery-debug` or
`brain-gallery-release` from the run's Artifacts. The release job also prints
an APK size breakdown so regressions are visible.

## Roadmap (gated — each phase funds the next)

- **Gate 0 · now:** video memory retrieval on Android. Nothing else exists.
- **Gate 1:** Rust core spike — translate `engine/` via UniFFI; Android consumes its own core.
- **Gate 2:** desktop scanner + any-file support (images, documents share the machinery).
- **Gate 3:** on-device taste profile — big-corps' recommendation mechanic, private by construction. *(The profile, its decay and its Tune weight landed; the reel now also remembers impressions across launches.)*

Queued next: peak-moment extraction, life-duplicates, event highlight reels,
blind-spot detection, counterfactual "why this and not that", and a single
intent surface with a pre-buffered ready set.

## Principles

1. **Offline is a feature**, not a limitation — the brain works on a plane.
2. **Explain every surface** — no black-box "recommended"; every card says why.
3. **Battery is a budget** — cascade cheap-to-deep, never brute-force.
4. **Your data is the moat** — big tech feeds you the world's content; this feeds you *yours*.

## License

MIT — see [LICENSE](LICENSE). Third-party component licenses are listed there too.
