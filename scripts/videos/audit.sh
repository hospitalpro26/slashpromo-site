#!/usr/bin/env bash
set -euo pipefail
node --check assets/site.js
node scripts/test-directory-additions.mjs
node scripts/audit-site.mjs
node scripts/audit-seo-geo.mjs
node scripts/test-whatsapp-handoff.mjs
node scripts/audit-profile-quality.mjs
