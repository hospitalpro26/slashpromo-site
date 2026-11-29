# Selective TOACS downloads — integration handoff

Baseline: Android 0.12.11. This branch is preparatory, not a release.

## Existing components
- ToacsCategory: stable IDs for 12 categories and legacy asset names.
- LibraryActivity: shared catalog menu, still reads bundled assets.
- ToacsPackStore: private per-category installed/staging/archive paths.
- ToacsDownloadState: durable job IDs; not an actual download service.
- ToacsPackExtractor: bounded ZIP extraction with filename allowlist.
- ToacsPackValidator: checks trusted file hashes, station data and image references.
- ToacsPackInstaller: validated staging promotion and previous-version recovery.

## Proposed format (schema 1)
A trusted catalog supplies each category ID, display title, station count, monotonic
content version, HTTPS archive URL, archive byte size and SHA-256, and a manifest
object containing category, schemaVersion, version, stationCount and sha256
(a mapping from relative filename to SHA-256). ZIP contains only station JSON
and, for clinical categories, referenced images in ecg/ or xray/.
The installed manifest is written locally after verification, not read from ZIP.
Authenticate catalog provenance, enforce entitlement if required, verify archive
size/hash and all file hashes before promotion. Never trust a checksum supplied
only inside the archive. Confirm rights and review status before hosting content.

## Integration remaining
1. Build independent packs and authenticated/versioned catalog in release pipeline.
   Preserve stable station IDs and clinical image credits. Confirm current counts
   and source schemas; do not publish material without appropriate rights.
2. Choose persistent downloader (DownloadManager or equivalent). Explicit user
   selection is required to enqueue. Persist/reconcile jobs after process death;
   prevent duplicate jobs. Distinguish queued, downloading, paused, downloaded,
   installing, installed, update available and failed. If using DownloadManager,
   account for its destination limitations and copy verified bytes into private
   staging. Manual pause/resume may require a different downloader.
3. Serialize install, recovery, removal and cache invalidation per category;
   enforce monotonic versions, avoid concurrent readers during promotion, and
   handle stale staging, disk exhaustion and process termination. Audit installer
   for crash durability; it is not a fully transactional database.
4. Integrate local store with LibraryActivity station and image readers. Invalidate
   stationPacks cache after install/update/removal. Avoid automatic content fetch.
   Show all available categories, even if not bundled. Preserve bookmark IDs.
5. Decide upgrade policy: existing bundled assets can remain available in old APK;
   migration into private packs must be explicit or approved, and must not erase
   user data. New APK must omit exam JSON and ECG/X-ray images after remote packs
   have been tested. Keep existing books and authentication intact.
6. Add individual removal confirmation; delete only selected category content,
   never notes, bookmarks, highlights, study progress or other packs.

## Release gates
- Clean install: opening exam catalog downloads zero category payloads.
- Select Gastroenterology: only that category transfers; offline reading works.
- Select ECG and X-ray separately: all references resolve offline.
- Background, process death, reboot, lost network, duplicate taps and retries.
- Corrupt ZIP, wrong digest, traversal, oversized entry, missing image, malformed
  question, duplicate ID, wrong category/version, catalog tampering.
- Interrupted promotion and failed update retain prior readable content.
- Removing one category leaves other categories and study data unchanged.
- Upgrade from 0.12.11 with existing account, books, notes and bookmarks.
- Inspect APK contents and size; test signed update on real Android device.
- Build and release only after review. No production deployment on this branch
  has been performed or verified.

## Subsequent branch changes
- ToacsDownloadController: explicit per-category DownloadManager enqueue, durable job lookup, progress and completed descriptor access. No automatic enqueue.
- ToacsArchiveVerifier: bounded private copy with trusted archive length and SHA-256 checks.
- LibraryActivity: installed-pack reader and clinical image access, legacy bundled fallback, refresh on category entry. Presence checks are not independent integrity validation; ensure installation/recovery and reader access are serialized. Reader integration is untested.
- Outstanding: authenticated catalog, pack generator/hosting, explicit download UI, controller-to-installer orchestration, recovery and removal, eliminating legacy bundled assets, version/cache synchronization, and release gates. Do not represent DownloadManager as supporting explicit manual pause/resume without implementing that capability.
