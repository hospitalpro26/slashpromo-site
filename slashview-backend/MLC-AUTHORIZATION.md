# MLC authorization and offline certificates

MLC access is disabled until the verified owner assigns a hospital and proforma to a verified, approved account in the Android Owner Centre. Existing study access does not grant MLC access. A doctor cannot change the assigned hospital, stamp, registration, or signature through the API.

## Deployment

Apply `migrations/0012_mlc_authorization.sql` to the **existing, dedicated Slashview authentication D1 database** before deploying the refreshed `dashboard-worker.js`. The migration only adds `mlc_hospitals`, `mlc_profiles`, and `mlc_audit`, and an initial hospital catalogue row. It does not create doctor authorizations or alter existing accounts. Do not run it against Slashpromo's or Slashcure's databases. The same definitions are included in `schema.sql` for fresh installations.

Generate and check the deployment bundle with:

```sh
node scripts/build-slashview-backend.mjs
node scripts/build-slashview-backend.mjs --check
node --test slashview-backend/tests/*.test.mjs
```

The existing authentication configuration, verified Google owner identity, and D1 binding are reused. No signing key, new public credential, mailer, or patient database is required. The authenticated owner API must remain enabled through the existing `REVIEW_ADMIN_ENABLED` control; the server verifies owner identity and the session's authorized installation for every MLC administration request.

## Hospital and proforma

The first supported layout is `sindh-provisional-v1`, version 1. The initial catalogue entry follows the supplied Taluka Hospital Lakhi Ghulam Shah provisional certificate heading and field structure. The sample doctor's stamp is not preassigned to any user. The owner must enter and approve the actual issuing doctor's details. Other hospital entries can be added by the owner with this same supported layout; arbitrary uploaded proformas are not supported by this release.

Hospital catalogue entries are immutable. Each assignment stores an immutable snapshot of the selected heading, hospital, district, phone, proforma version and reference prefix. A doctor has exactly one current assignment, enforced by the `mlc_profiles.account_id` primary key. An owner reassignment replaces that profile with a new revision; old device records can retain their original issuing snapshot. Concurrent updates require the expected revision and return `409 revision_conflict` rather than silently overwriting a newer approval.

## API contract

All endpoints require the existing bearer session and `X-Slashview-Installation` header matching the session's authorized installation. Owner endpoints additionally require the existing verified Google owner identity. Requests and responses are marked `Cache-Control: no-store`.

- `GET /v1/mlc/profile`: returns only the signed-in account's enabled profile with `serverTime`, `expiresAt` (Unix milliseconds) and `installationId`. Query parameters and doctor edits are rejected. Missing or suspended MLC access returns `403` with `code: mlc_disabled`.
- `GET /v1/owner/mlc?q=<optional name or email>`: returns an eligible account selector (up to 100), the matching current profiles for every returned account (up to 100), hospital catalogue (up to 200), supported templates and `offlineDays: 7`. `hasMoreAccounts`, `hasMoreProfiles` and `hasMoreHospitals` accurately describe truncated lists. Search narrows account and profile results. Signature image bytes are never returned in this list.
- `POST /v1/owner/mlc/assign`: accepts `accountId`, `hospitalId`, `doctorName`, `designation`, `pmdc`, `stampText`, optional `signaturePng`, and `expectedRevision` (0 for a new assignment). This enables the profile and fixes its hospital and proforma. Omit the signature to retain an existing one only when the doctor name, registration and hospital identity are unchanged; supply an empty string to clear it. Changing identity or hospital clears an omitted signature. Only a PNG data URL up to 256 KB and 2048 × 1024 pixels is accepted. A signature may remain pending.
- `POST /v1/owner/mlc/suspend`: accepts `accountId` and `expectedRevision`, disables new authorizations and records a new revision.
- `POST /v1/owner/mlc/hospital`: accepts `name`, `district`, `heading`, `phone` (optional), `referencePrefix` and `templateId`. Only the supported template is accepted. Existing matching catalogue entries are returned instead of duplicated.

Example profile shape (synthetic doctor only):

```json
{
  "accountId": "00000000000000000000000000000000",
  "revision": 1,
  "doctor": {
    "name": "Dr. Example",
    "designation": "Medical Officer",
    "pmdc": "EXAMPLE",
    "stampText": "Dr. Example\nMedical Officer",
    "signaturePng": ""
  },
  "hospital": {
    "id": "taluka-lakhi-ghulam-shah",
    "name": "Taluka Hospital Lakhi Ghulam Shah",
    "district": "Shikarpur",
    "heading": "OFFICE OF THE CASUALTY MEDICAL OFFICER",
    "phone": "0726 573044",
    "templateId": "sindh-provisional-v1",
    "templateVersion": 1,
    "referencePrefix": "CMO/THL/"
  }
}
```

## Offline boundaries

The backend supplies authorization metadata over authenticated TLS. The Android app must validate the account and installation binding, supported template, server time and expiry, then protect the cached authorization with Android Keystore. A cached authorization is valid for at most seven days, or the remainder of the account's membership if earlier. Local wall-clock rollback and device boot handling must not extend this period. This is an app-enforced offline lease, not a server-signed or independently verifiable certificate.

Owner suspension, hospital changes, session/device revocation and membership changes are detected when the device successfully reconnects. An offline device cannot receive an immediate revocation and may use its previously granted authorization until it expires. The app must discard cached authorization on confirmed unauthorized/disabled responses and require a refresh after expiry. Temporary network errors must never create or extend authorization.

Patient details, injury descriptions, drafts, certificate PDFs and the separate local MLC password are **not accepted or stored by these endpoints**. Only approved doctor/hospital identity and authorization metadata are stored. Owner assignment/suspension audits record account IDs, operator IDs, action, revision and time, without duplicating signatures. The PNG signature is an approved image for the form; it is not a cryptographic PDF digital signature.
