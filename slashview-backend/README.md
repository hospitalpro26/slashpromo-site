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
