# ADR-013: Arabic and English interface (internationalization)

**Status:** Accepted
**Date:** 2026-11-28
**Deciders:** mouri2001

## Context
The author wants the site in Arabic and English, with every error and success message in both languages and emails in the user's language. Arabic is written right to left, so layout must work in both directions. Adding this late means rewriting screens.

## Decision
- The React app keeps all text in translation files (one per language, for example with react-i18next) and never hard-codes text in components. Layout uses logical CSS properties (start and end, not left and right) so Arabic mirrors correctly. Both directions are tested from the first screen.
- Each user has `users.preferred_language` (`ar` or `en`), chosen at sign-up and changeable in settings. Google sign-in users start from the browser language. A visitor who is not signed in uses the browser language.
- The API returns a stable error code and a translated message chosen from the user's language (Spring `MessageSource`, the saved preference, then the `Accept-Language` header). The frontend can also translate from the code, so a missing server translation never breaks a screen.
- Emails (verification, password reset, deletion reminders) are sent in the user's language from templates in both languages.
- Terms of use and privacy text exist in both languages.
- CI fails when a translation key exists in one language file and not the other.
- Every new feature ships its strings in both languages in the same change.

## Options Considered

### Option A: Translation files, code-based errors, per-user language (chosen)
Complexity medium; effort about 15 to 25 hours across backend, frontend and emails (estimate, not measured). **Pros:** scales to a third language, testable. **Cons:** every string must be keyed.

### Option B: English first, Arabic later
**Rejected by author:** both from the start. Retrofitting right-to-left layout is expensive.

### Option C: Server-rendered translated pages
**Rejected:** the app is a React single-page app.

## Trade-off Analysis
Extra effort at the start buys a layout and message system that does not need rewriting. Arabic copy needs a native reader (the author).

## Consequences
- Easier: adding languages, consistent errors, accessible messages.
- Harder: every string is keyed, email templates double, screens are tested twice (left to right and right to left).
- Revisit: Arabic-Indic digits and date formats in the UI stage.

## Action Items
1. [ ] Add `users.preferred_language` to the first migration
2. [ ] Error envelope: stable code plus translated message
3. [ ] Translation key check in CI
4. [ ] Email templates in both languages
