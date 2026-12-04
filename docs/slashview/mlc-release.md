# Slashview 0.15.6 (Android version code 96): private MLC certificates

## Remembered MLC access in 0.15.6

The password screen includes **Remember MLC on this device**, selected by default. After one successful password entry or first-time vault setup, MLC can reopen on that device without another password prompt. Returning from another app or Android's PDF save dialog, reopening the app and passing the five-minute idle threshold no longer require repeated password entry while remembered access is enabled. Existing users enter their MLC password once after installing this update to enable it.

Remembered access stores a device-encrypted vault key in the app's no-backup storage, bound to the current account, sign-in session, installation and vault metadata. It never stores the password. Backgrounding still clears the sensitive screen and in-memory vault key; foreground return restores access only after the existing owner-authorization checks pass. Signing out, changing accounts, losing owner approval or an invalid offline authorization cannot be bypassed by remembered access. Normal approval refreshes retain remembered access for the same sign-in.

Signed issuance still requires reviewing the certificate, selecting the authorization checkbox and pressing **Issue**. Remembered access removes the repeated password field from that confirmation; it does not issue a certificate automatically. An explicit confirmation creates one-use signing permission under the current approved profile. The approved signature, selected stamp state and immutable issued PDF behavior are retained.

**Lock MLC Centre**, **Save & lock** and other explicit Lock actions remove remembered access immediately. The next opening requires the password. Leaving **Remember MLC on this device** unchecked retains the earlier password-only behavior, including background/idle locking and password confirmation for issuance. Ordinary back navigation or leaving the app preserves remembered access. Existing passwords, encrypted drafts and issued PDFs do not require migration or reset.

## Optional certificate stamp in 0.15.5

The PMDC registration number remains part of the owner-approved doctor profile and identity checks. It is labelled **profile only** in the doctor and owner screens. It is not appended to the printed stamp. A shared printable-stamp helper removes PMDC registration fragments already present in older approved stamp text without modifying the saved profile or signature image.

Each certificate form has a **Use stamp on certificate** switch. **On** includes the approved printable stamp; **Off** omits the stamp while retaining the approved signature and signing label. New forms and older drafts without the setting default to On, preserving the previous behavior until the doctor chooses Off. The choice is stored with the encrypted draft, restored when it is reopened, and carried into review, copied drafts and the issued PDF. It does not change the doctor's hospital, authorization revision or approved signature.

Review displays **Stamp: On** with the exact printable text, or **Stamp: Off**. The one-page layout reserves only the signing area actually needed. Signature approval and password confirmation still apply to signed issuance. Existing issued PDFs continue to download with their original bytes; this change applies to newly rendered drafts and newly issued certificates.

No backend deployment, database migration or profile reapproval is needed for this update. The existing Android build and native PDF workflow verify stamp-on/off output, profile-only PMDC, signature placement and draft persistence before release.

## Single-page paper proforma in 0.15.3

Newly generated certificates use a single portrait A4 page in the supplied paper form's style: centered hospital heading, reference/date and police addressee, boxed provisional certificate title, ruled patient and identification fields, injury descriptions, investigations, and a separate injury classification table. The owner-approved stamp and signature are reserved together at the bottom-right of that same page. Hospital identity, stamp and signature still come exclusively from the approved profile; the photograph's example identity is not copied into the app.

The renderer measures all complete entries before creating the PDF. It uses compact 9.5-point body text, with measured reflow down to 8.5 points for fuller forms, and uses remaining space for writing rules. It never clips a finding, omits an injury or remarks, scales the entire form to unreadable text, or creates a continuation page. If all the entries and the approved stamp cannot fit, the review screen displays a clear single-page capacity message and leaves the saved draft available for editing. Download and issuance remain disabled until that draft fits. The renderer checks again before issuance.

Existing issued PDFs retain their original stored bytes and layout when downloaded again. The new layout applies to newly rendered drafts and newly issued certificates. The signature-import and offline-download fixes from 0.15.2 are retained. No backend changes, database migration, password reset or hospital reassignment are required for this update.

Native Android tests verify a one-page draft and a fully populated signed one-page form, including all entered text, bottom-right signature/stamp, exact downloaded bytes and oversized-content rejection. Synthetic PDF and rendered PNG previews are retained with the emulator test artifacts for visual review.

## Signature and PDF download repair in 0.15.2

Owner signature import accepts PNG, JPG and WebP images up to 12 MB. It reads dimensions before decoding, applies supported orientation metadata, resizes the whole image while preserving its aspect ratio and transparency, and converts it locally to the existing server format: PNG at most 256 KB and 2048 × 1024 pixels. Images above the bounded pixel limit or unreadable files are rejected with a visible retry message. The preview is the exact normalized image that will be uploaded; the app does not crop, invent or redraw the signature.

Use **Choose authorized signature image → Use signature → Save profile & signature → Save & approve**. The editor explicitly labels a selected image as not saved. Signature import blocks saving until review completes; saving confirms the server's revision and configured-signature result. The assignment list then shows **Signature saved** or **Signature pending**. The doctor must refresh approval before using the new signature; **Open my MLC Centre & refresh approval** starts that check for the signed-in account. An older draft can be copied for review under the new profile when its hospital and proforma are unchanged.

On Android 10 and later, PDF downloads go directly to **Downloads / Slashview**. A newly created download remains pending while bytes are written, and is published only after a final authorization and foreground check. Failed downloads remove only their newly created pending entry and offer Retry. The completed screen includes **Open downloaded PDF**. Android 7–9 keep the document picker and a clearly labelled unlock-to-finish step; an opaque request survives Activity recreation, while patient fields, PDF bytes, signatures and passwords are excluded from saved instance state.

Regression tests cover the owner image picker, server-confirmed save, direct downloads, provider failures and the old-Android picker handoff. The separate **MLC real Android PDF and download tests** workflow verifies actual native PDF generation, MediaStore downloads, reopening, visible content/signature and cleanup after authorization is lost. The 0.15.2 gate covered signed multipage output; the current gate enforces the single-page format introduced in 0.15.3. All test data and signature strokes are synthetic.

## Password setup repair in 0.15.1

The authorization refresh and password operation are serialized so that a delayed approval response cannot replace a successful vault setup with the old setup screen. Password validation keeps both entries available for correction and shows an error beside the affected field. If setup previously saved the vault but did not open the MLC Centre, the app uses the existing password to unlock that vault. Install this update over the existing app; the repair does not reset the password, erase local MLC records, or require a new hospital assignment.

## User flow

The home screen has a separate **MLC Certificates** entry. The doctor must already be signed into an approved Slashview account. MLC access remains disabled until the owner assigns that account one hospital, one supported proforma, a doctor identity and stamp. These fields are read-only for the doctor.

In **Online account → Membership → Owner Centre → MLC access**, the owner selects a verified member, selects an approved hospital, supplies the doctor's name, designation, profile-only PMDC number and stamp text, and approves the assignment. The original supplied Taluka Hospital Lakhi Ghulam Shah provisional form is included as `sindh-provisional-v1`. The owner can add hospitals using this reviewed layout; a different proforma layout requires a new reviewed template implementation. No doctor identity, real stamp or signature from the example photograph is distributed as a default signing identity.

The doctor refreshes approval online, creates a separate 12–128 character MLC password, and fills the certificate. Inputs include the official register number, police reference, patient information, identification marks, incident/arrival dates and times, history, numbered injuries and their classifications, investigations and remarks. Medical findings are entered by the doctor. The app does not infer injury type, weapon, duration or legal classification.

Drafts are automatically encrypted on the device. Review shows all entries and the selected stamp state, with printable stamp text when enabled. **Download unsigned draft PDF** is available before signature setup and marks every page as an unsigned draft. Signed issuance requires the owner's configured signature, all required certificate fields and explicit doctor confirmation. Password re-entry is required only when remembered access is disabled. The exact issued PDF is retained encrypted and cannot be overwritten in the app. Its original bytes can be downloaded again.

PDF generation uses native Android APIs entirely offline. Android 10 and later save to Downloads / Slashview; Android 7–9 use the device's Save dialog. Remembered access reopens MLC on return to finish saving; users who disabled it enter their password. Filenames contain the certificate reference, never the patient's name. The exported PDF is an ordinary unencrypted document in that destination; its signature is the approved signature image, not a PKI digital signature or a claim of authority acceptance.

Adding a signature or changing another approved field increments the profile revision. Existing drafts remain retained. If the hospital and proforma are unchanged, the doctor can explicitly copy an earlier draft into a new draft under the updated profile and review it. Drafts cannot be moved across hospitals. Previously issued PDFs always retain their original identity and content.

## Security and operational boundaries

- Server authorization is required for all profile reads and owner changes; ownership uses the existing verified Google owner and installation-bound session checks.
- One profile row per account enforces one active hospital/proforma. Revision checks and an atomic audit entry protect concurrent owner edits. Patient fields and PDFs have no server upload endpoint.
- Offline authorization is device/session bound, sealed with Android Keystore, and valid for at most seven days or the remaining membership period. The authorization is refreshed on entry or through the refresh control. A device restart, account/session change, expiry or clock rollback requires an online check.
- Owner suspension cannot immediately reach an offline phone. Existing offline access ends at its bounded expiry; an authoritative denial during a refresh removes the local grant immediately.
- A random per-account vault key encrypts forms, local audit events and issued PDFs using AES-256-GCM. The vault key is protected by the separate password with PBKDF2 (600,000 iterations, SHA-256 where supported, SHA-1 compatibility on older providers), and its metadata is additionally sealed with Android Keystore. Wrong-password attempts are throttled.
- MLC screens and signature dialogs always block screenshots, independent of the study reader's owner screenshot setting. Patient fields are excluded from view-state saving, personalized keyboard learning where supported and Android backup.
- MLC clears its sensitive screen and in-memory vault key when backgrounded. With remembered access enabled, the device-sealed key restores access after current account and owner authorization checks; explicit Lock actions remove that saved access. Password-only mode also locks after five minutes without interaction. The password cannot be recovered; uninstalling/clearing app data also removes device keys and local records. This release does not add an MLC backup/recovery mechanism.
- Enter an official register number. Offline devices cannot reserve a global hospital serial number; duplicate prevention is local to the doctor's records on this device.
- Stored records are encrypted and authenticated, and issued PDFs are immutable inside this app. This is not a guarantee against a compromised/rooted device or external editing of an exported PDF.

## Deployment

1. Run `node scripts/test-android-native.mjs`, the existing Android unit/debug build, and the **MLC real Android PDF and download tests** workflow. For backend changes also run `node scripts/build-slashview-backend.mjs --check` and `node --test slashview-backend/tests/*.test.mjs`.
2. Apply only `slashview-backend/migrations/0012_mlc_authorization.sql` to the existing `slashview-auth` D1 database. It is additive and idempotent. Never run a destructive bootstrap or another site's schema against this database.
3. Deploy the generated `slashview-backend/dashboard-worker.js` bundle to the existing `slashview-api` Worker, preserving every existing binding/secret and setting. No new secrets or global MLC activation flags are required.
4. Verify service health and that unauthenticated MLC requests are denied. No real doctor should be activated as part of deployment.
5. Merge the reviewed Android version bump to main. The existing **Android signed release (one approval)** workflow uses the protected `android-release` environment and existing signing key, then publishes `android-96`. Keep its signing and approval controls unchanged. The 0.15.1 through 0.15.6 updates only change Android code; the existing 0.15.0 backend deployment and database migration remain in place.
6. Verify the final release's APK/manifest and workflow conclusion before calling the Android update published.

The authorized owner supplies the doctor's signature through the app. Deploying this module does not authorize an arbitrary doctor or assign the example form's stamped identity to another account.
