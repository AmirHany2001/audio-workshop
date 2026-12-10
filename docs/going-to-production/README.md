# Going to production: what to improve later

This folder is the memory of everything we decided to postpone. Nothing here is needed while the app is used by the
author and a few friends. Read it when the author says the app is going to real users ("let's make it production",
"let's pay for a server", "let's harden it").

## The phases

| Phase | Who uses it | State | What matters |
|---|---|---|---|
| 1. Private trial (now, first months) | The author and a few friends, invite only | Free tiers: Render Free, Vercel Hobby, Neon Free, R2 | Learn what is missing, find bugs, decide if the tool is good. Do not spend money. |
| 2. Real production | Real people, possibly open sign-up | Paid hosting, own domain, monitoring, backups | Everything in `checklist.md` marked "before real users" |

The author decides when phase 2 starts. Until then, do the normal feature work and keep this folder up to date:
whenever a task makes a shortcut ("accepted for the private phase"), add it to `known-limitations.md`.

## Files

| File | Content |
|---|---|
| [checklist.md](checklist.md) | The work to do, grouped by area, each item with why it matters and when it is needed |
| [hosting-and-costs.md](hosting-and-costs.md) | What the free tiers limit, what to buy first, and the upgrade path (prices must be checked again) |
| [manual-test-plan.md](manual-test-plan.md) | The short path for the author and Claude to test the finished app together before any friend gets a link: preparation, measurements, scenarios, last checks |
| [known-limitations.md](known-limitations.md) | Shortcuts and measured weaknesses of the current code, with the place in the code or docs |

## Hard stop (ADR-015)

No public launch, open sign-up, sharing feature or paid use before the Demucs weights licence and the music copyright
position are rechecked (`docs/adr/ADR-015-licences-and-private-use.md`, `docs/licences.md`). This applies even if
everything else in the checklist is done.

## How Claude should use this folder

1. When the author says "go to production" (or similar), read all four files first, then propose an order and ask
   which items to do now. Do not start changing hosting or security settings before the author agrees.
2. Re-measure before trusting a number here. Free-tier limits and prices change, and every figure marked VERIFY was
   not checked.
3. Update these files when a task finishes an item (tick it and write the date) or creates a new shortcut.

## ملخص بالعربي

الفولدر ده فيه كل الحاجات اللي أجّلناها عشان نشتغل بدون فلوس في الشهور الأولى (تجربة بينك وبين صحابك). لما تقول
"خلّينا نطلّعه برودكشن حقيقي" هقرا الفولدر ده، وأقترح عليك ترتيب الشغل، وانت توافق قبل ما أغيّر أي حاجة. وفي
حاجة واحدة مش بتتجاوز: لازم نراجع رخصة Demucs وحقوق الموسيقى قبل أي إطلاق عام (ADR-015).
