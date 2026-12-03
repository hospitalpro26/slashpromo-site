# Slashview Owner Centre — 0.15.4

## Purpose

The previous Owner Centre mixed member records, communication shortcuts, screenshot settings and account-navigation links in a single long page. The new native workspace gives the owner an overview and a dedicated screen for each task.

## What changes

- A dedicated, unexported `OwnerCentreActivity` opens from the existing Membership → Owner Centre entry.
- A navy and teal overview shows pending registrations and registered, free-trial and paid member counts. Five destinations open Members, MLC access, Messages, Notifications and App privacy.
- Members has a name search, All / Pending / Approved / Unverified filters, visible status badges, confirmation before approval or device reset, and automatic refresh after a successful change.
- Messages and Notifications have Inbox / Sent tabs, clear recipient selection, readable conversation cards, grouped composition and draft-discard confirmation. Refresh preserves an open draft. Broadcast confirmation and request idempotency remain in place.
- The notification URL validator accepts the exact inbox, sent and pagination parameters produced by the app. It continues to reject unrecognized parameters and routes.
- MLC authorization screens group doctor search, hospital/proforma selection, certificate identity, stamp, signature and approval. Longer explanations are available in a protected guide dialog. Signature import, review, revision checks, suspension and locking remain available.
- App privacy shows the confirmed screenshot setting and one explicit change action. A failed save does not replace the cached policy.
- New-control badges retain the existing preference keys and clear only when the associated workspace is opened.

## Data and access

The member summary service returns global counts and the latest 50 registered accounts. Search and filters apply only to those recent records; the interface states this limitation. Pending registrations can include unverified email addresses, and an approved account is not necessarily on a current trial or paid subscription.

Owner access is checked online before administrative controls and member records are shown. Requests remain tied to the originating session. Private state is cleared on access loss or leaving the activity, and late responses cannot unlock another session. MLC records and owner windows retain screenshot protection independently of the study-app screenshot preference.

This update does not change backend data, hospital assignments, existing certificates, study downloads or the signing key.

## Validation

Focused tests are in `OwnerCentreActivityTest`, `MessageCentreOwnerTest`, `AccountMessagePathTest` and the existing `MlcSignatureImportTest`. They cover navigation, recent-member filtering, authorization failure, stale responses and queued mutations, confirmed administrative actions, notification URL validation, draft handling, broadcast retries and signature import.

Native preview fixtures contain synthetic counts and demo members. Normal mobile width and a narrow screen with larger text are checked using the real Android view hierarchy. No live member is approved, device reset, policy change or message send is required for these tests.

The standard Android build and signed-release workflow remain the release gates. Publishing requires the existing `android-release` approval; this change does not remove or weaken it.
