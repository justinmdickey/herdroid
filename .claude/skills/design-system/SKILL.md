---
name: design-system
description: The design language Herdroid follows - OLED black dark theme (light opt-in), one swappable accent, Inter, 8 dp grid, plain short UI copy ("say less"). Use when building or reviewing any screen, choosing colours, type or spacing, or writing UI text in Herdroid.
---

# Herdroid design rules

The owner's shared design system is a private reference; this file is the working copy for this repo. Colours live only in `app/src/main/java/dev/dickey/herdroid/ui/theme`; never hardcode a hex value or a literal black/white in a screen. A starting point, not a rulebook: depart where content calls for it and be able to say why. Herdr is the feature base only; do not clone the official app's layouts.

## Principles
1. **OLED black first.** Dark is the default; light is opt-in (Settings, Theme: System / Light / Dark, applied live). Lift with `surface` then `raised`, separate with `hairline`. No shadows, gradients or card borders.
2. **Content first.** The user's agents and conversations are the interface; chrome stays grey and small.
3. **One accent, and it means something.** It marks only what you can act on or what is current (primary button, text action, selected tab or chip, current row, focus ring). Never decoration or headings. The user picks it in Settings, Accent (8 swatches, Gold default, no custom hex).
4. **Say less.** Remove before adding.
5. **Native, not identical.** Material 3 and Android navigation, predictive back, haptics, motion, native sheets and menus.

## Tokens
| Token | Dark | Light |
|---|---|---|
| background | #000000 | #F1F1EE |
| surface | #0E0E0E | #F9F9F7 |
| raised | #141414 | #FFFFFF |
| hairline | #1A1A1A | #E4E4E0 |
| track | #262626 | #D6D6D1 |
| text / secondary / muted | #F2F2F2 / #A6A6A6 / #8C8C8C | #161616 / #575757 / #696969 |
| error / success / warning / info | #CF6679 / #22C55E / #F59E0B / #3B82F6 | #B3261E / #157A3C / #A3530A / #1F5FCC |
| destructive | #B3261E (text label) | #B3261E (white label) |

- Accent swatches (fill, same in both themes): Gold #E9B949, Orange #F08A4B, Red #E5646E, Pink #E883B5, Purple #A98BFF, Blue #5B9BF5, Teal #3CC4B5, Green #6CC56F. `on-accent` is black. `accent-text` (the accent drawn as text or icon on the ground) equals the accent in dark; in light it is a darker tone per swatch (Gold stays #E9B949 on purpose, do not "fix" it).
- No grey outside the three text greys. A state always has a word or an icon, never colour alone (success and error are close in lightness).
- Screenshot tests run in both themes.

## Type, space, shape
- Inter 400/500/600/700 (bundled, `assets/fonts`). One page title per screen; `row-title` over `body` in rows; nothing in running text under 13 sp. Sentence case; tracked capitals only for a structural label.
- Spacing steps 4/8/12/16/20/24 dp; rows pad 16 at the sides; full-screen views and empty states pad 24. Every touch target has a 48 dp area. Pills are 34 tall.
- Radii by what the thing is: controls small, cards and pictures medium, sheet tops 16, pills and circles fully round.
- Motion is short: taps quick, content swaps standard, pages slide, overlays slide up, nothing bounces; honour reduced-motion settings.
- Icons: line icons, 24 grid, 2 px stroke, round caps, no fill, drawn in code; idle `text-secondary`, active accent. No emoji as icons.

## Settings standard
Sections in order: Server/Machines, app sections, Notifications, Appearance (Theme above Accent), Data, About. Each section's rows sit in a rounded `surface` card (14 radius, 12 side margin) on the background with a muted caps label above. One line per row; everything saves at once.

## Voice and copy
- Plain, short, active. No exclamation marks, emoji, "please", "successfully", "Loading...".
- Say what happened ("Saved", "Removed Front door" with Undo). Errors say what failed plus one action ("Couldn't reach the machine" + Try again).
- Buttons are verbs; the way out is Cancel, Dismiss or Later. Menu items that open a further step end in an ellipsis ("Move to...").
- Join facts with a middle dot ("billing-api · 3 agents"). No jargon in the UI.
- Fewer words: a label is one or two words, a message one line, no caption that repeats what the screen names, no sentence under a control (rename the control instead), one way to do each thing, quiet by default (no greetings, tips or empty-state essays).

## Before a screen ships
Check against the HANDOFF "Product and design rules": taps to act, one obvious primary action, both themes in screenshot tests, demo mode shows it, words cut once more. Send screenshots of big UI changes to the owner for steering.
