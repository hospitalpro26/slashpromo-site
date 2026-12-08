# Davidson downloads and offline reading

Davidson’s original pages, search index and pancreatitis text views use the private book already downloaded on the device. The APK contains navigation metadata only. A separate copy of each topic is unnecessary.

The reader now exposes **Downloads & offline** on its home screen and pancreatitis topic pages. Before installation, **Download for offline** queues the existing verified Davidson book download. Afterwards the reader shows the storage size, offline readiness and approval renewal date. The status requires both readable book files and a valid account-bound offline grant.

## Reliability changes

- Version 0.37.1 (139) shows live percentage and received/total MB, followed by explicit verification and installation stages. Completion reaches 100% only after successful verification, installation and offline approval renewal. Home and Downloads & offline reflect transfer changes without reopening the screen.
- Queued, paused, interrupted and failed transfers have distinct states. A lost Android job becomes paused, and a historical completion cannot claim that missing Davidson files are still downloaded.
- Text preparation has its own progress indicator and does not download another copy of the book. Existing intact downloads are reused by the update.
- A pending transfer no longer hides an intact Davidson installation.
- A network connection without validated internet uses the existing offline grant immediately.
- Background book downloads renew the offline grant before reporting completion. If material was saved but renewal fails, the status says to reconnect rather than claiming the content is ready offline.
- Missing or expired offline approval asks the reader to reconnect instead of asking for another one-time code. It does not delete downloaded content.
- Incomplete Davidson installations can be repaired using a hash-verified staged archive. If the replacement rename fails, the previous directory is restored.
- Reader and background grant updates serialize access to their atomic ticket files.

Owner approval, session/device binding, explicit online revocation, and the existing 30-day offline validity remain enforced. Signing out requires online approval to be renewed after signing in again. External websites and medicine source links still need internet; Drugs & Dosages reference text is already bundled for offline use.

## Verification

Regression coverage includes offline launch and activity restart, Wi-Fi without internet, pending downloads, missing/expired grants, changed sessions, explicit revocation, keystore failures, background grant renewal, concurrent readers/writers, cache readiness, and interrupted repair. Synthetic book fixtures are used; no private book pages are added to the repository or APK.

Version 0.36.1 (137), checked 8 December 2026: all 175 automated tests across 30 suites passed with no failures or skips. Debug APK assembly, native structural checks, the medicine catalog validator, and private-study exclusion checks passed. Production publication also runs the signed release workflow.
