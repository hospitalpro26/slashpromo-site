# Slashview authentication foundation (v0.8.0)
Standalone Cloudflare Worker and dedicated D1 database. Never bind the Slashpromo Q&A database. No credentials in source. This is a review-only foundation, not a production service.
- Create a separate D1 database, apply schema.sql, copy wrangler.example.toml to a local wrangler.toml with its actual ID, and deploy only after review.
- Pending accounts cannot log in. Email verification delivery, administrator approval UI, subscription entitlement checks, device limits and Android authentication UI are subsequent work. No approval bypass or bootstrap public endpoint.
- New manual passwords use salted scrypt (N=32768, r=8, p=3). Existing PBKDF2 hashes retain their original format. opaque session tokens are hashed at rest and use persistent sign-in for updated Android clients. Persistent sessions require the original installation identifier on authenticated requests and stay valid until logout or revocation. Older clients retain the 24-hour expiry. Rate limits are persisted in D1. Validate real Worker CPU limits and abuse protections before launch.
- Do not enable mandatory login until owner access, verification, recovery, data-preserving offline access and subscription expiry are tested.
- Add scheduled cleanup of expired sessions/rate-limit buckets, email verification and password reset, admin MFA and audit log before public access. Existing Android application ID and library files must remain unchanged.
- Approved policy: three calendar months from approval, $1 monthly, two devices, manual payment initially; no deletion of personal books on expiry.

## Google sign-in
Use Android Credential Manager with Google ID tokens and a dedicated Slashview OAuth configuration. Validate signature, issuer, audience, expiration and one-time nonce server-side. Use Google subject as stable identity; never automatically merge existing password accounts based only on matching email. Require explicit authenticated linking. Verified Google email can satisfy email verification, but new accounts remain pending administrator approval. Existing approval, trial, entitlement and device restrictions apply identically. No OAuth client secrets in the APK. Configure production signing certificate and client IDs before enabling the preview control. Google sign-in is not active yet.

## Review dashboard and consent
admin-preview.html is a local review client, not a deployed admin route. Serve it only behind authenticated administrator access with MFA, same-origin API, audit logging and secure headers. The operator token is an interim review mechanism, not a production administrator identity. Registration defaults off and requires explicit consent flags and review-1 policy version; replace this version with finalized published policy versions before enabling. No marketing opt-in is collected yet. Google token validation and Android Credential Manager remain pending OAuth setup and implementation.

Apply migration `0010_persistent_sessions.sql` before deploying the updated Worker. An updated Android installation upgrades a still-valid legacy session on its next authenticated request. Expired legacy sessions require a fresh login to enroll.

## MLC hospital authorization (December 2026)

The Android MLC Centre uses separate, default-deny owner approval. Apply migration `0012_mlc_authorization.sql` before the refreshed Worker bundle. Owner assignment fixes one hospital, supported proforma and issuing identity per doctor, while the Android application handles password-protected records and PDF generation locally. Signature configuration may remain pending. See [MLC-AUTHORIZATION.md](MLC-AUTHORIZATION.md) for endpoints, validation, audit records and the seven-day offline revocation boundary. These routes never store patient certificate data.

## One Exam Preparation password across sections

Apply `migrations/0029_exam_member_policy.sql` before deploying the generated Worker. It creates a per-account permissions table and a read-only view of explicit earlier revocations. It keeps all existing grants and codes in place. The first explicit policy save for each member replaces the fallback list of blocked sections.

Use **Owner Centre → Exam Preparation access** to find a Google-registered member. Set that member’s allowed sections, save, then issue a personal code. Redeeming it consumes the code and immediately opens permitted sections. A second approval applies only to older pending requests. Issuing, replacing or revoking a code has no effect on the permission list. The owner retains access automatically. Email-only members need a Google membership. Accounts are never merged by email.

A policy save uses its own revision to prevent conflicting edits. Blocking CMDT covers its banks. Blocking TOACS at Your Tips covers the separate MCQs section. Copy and WhatsApp start disabled. When enabled, each operation checks the current session, account and permissions online and exports a single question. Answers, explanations and page references appear only after an answer is selected. The controls cover actions inside Slashview. They cannot retract previously shared text or secure copies obtained elsewhere.

The Android and web clients send `X-Slashview-Exam: 2`. Old clients with section restrictions must update before renewing access. Updated clients need one online check after upgrading and retain the existing offline limits of 30 days for Android and 24 hours for the web. Changes reach disconnected devices when they reconnect or the stored grant expires. An active exam checks for changes about once per minute while online.

Regenerate with `node scripts/build-slashview-backend.mjs` and check with `node scripts/build-slashview-backend.mjs --check`. Run `node --test slashview-backend/tests/*.test.mjs` on Node 24 before release. The private iPhone web Worker must also enforce the rule before handing out materials.

## Latest Treatment & Guidelines

Build 166 and the web reader use the existing Google-linked exam password from a separate home entry. Apply migration `0030_treatment.sql` once. Load each private adult study pack in `treatment_packs` under its system slug with edition `CMDT 2026`. Keep the cards and book out of the public repository and APK. New packs require corresponding Owner Centre switches, server validation and tests on both clients.

Approved members initially have Neurology and Cardiology unless CMDT was restricted. Gastroenterology requires an explicit per-member grant. The owner can change each system independently in the treatment settings. Original PDF access starts off even for existing members. It requires the CMDT section and an explicit original PDF grant. This includes every piece of the full study ZIP. Question banks are separately accessible with the CMDT section. Older clients without `X-Slashview-Treatment: 1` lack a separate PDF gate, so the CMDT reader is restricted on those clients until updated or explicitly approved. Offline tickets expire as above. Revocation cannot recover independent copies.

## Treatment study edition

Build 168 and the updated web reader request the expanded treatment packs with
`X-Slashview-Study: 2`. Store the complete private JSON arrays in `treatment_packs`
under `neurology-study2` and `cardiology-study2`. Keep the original system keys for
legacy clients. A missing study edition falls back to that system's original pack.
Both versions use the same per-member controls, route names and bookmark IDs.
Validate both the current and legacy packs before making future content changes.
Keep study data out of public source files, tests and installation packages.


## Gastroenterology

Build 169 and the web reader use the same study header for Gastroenterology.
Store its private study array under `gastroenterology-study2`. Old tickets
without a Gastroenterology flag retain their other systems. When an older owner
app saves the original four settings, the API retains the Gastroenterology choice
for the expected policy revision. Access to the original book remains separate.
