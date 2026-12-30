# DESIGN.md — Simulated Wallet Ledger

Visual specification for **Simulated Wallet Ledger** (`simulated-wallet-ledger`), adapted from the neutral developer-tool design system preset (`cal` via `awesome-design`). All brand references, copy, and product examples belong strictly to this study project.

## Terafox assets

The [design sheet](docs/design-system.svg) shows the palette, type scale, motion curves and controls alongside a balanced transfer.

The two pages of the [fox emblem](frontend/public/ledger.svg) mirror the debit and credit in each transfer. The favicon uses the emblem alone. The header uses the [Carteira Simulada wordmark](frontend/public/brand-wordmark.svg) at 190 × 32 px and switches to the 32 px emblem below 375 px. Both versions keep the same accessible name. The lettering uses Inter outlines so the spacing stays fixed without a font request.

## Principles

- **Terafox study workspace.** Deep teal surfaces carry pale text and crisp outlines. Use warm orange for the primary action, cool cyan for links and tabular numerals for amounts. Avoid bank imagery.
- **Persistent simulation disclaimer:** every screen ends with the amber-tinted simulation notice, and the entry page displays it prominently near the main actions. Always write **`fictícios`** next to balances (for example, `R$ 1.000,00 fictícios`).
- **CSP-safe assets:** self-host `@fontsource-variable/inter` (no external font CDNs) and draw icons as crisp inline stroke SVGs (`20px`, `stroke-width: 1.75`).
- **Operate mode restraint:** compact type scale, predictable forms with explicit labels, accessible error/empty/loading/success states, and zero decorative clutter (no eyebrows/kickers, no `01/02/03` numbering, no one-sided accent bars, no nested cards, no gradient text).

## Colors

| Token | Value | Use |
|---|---|---|
| `--color-canvas` | `#0F1C1E` | Page and input background |
| `--color-surface` | `#152528` | Cards and top bar |
| `--color-surface-subtle` | `#1D3337` | Hover fills and skeletons |
| `--color-border` | `#2D484C` | Full 1px card and table borders |
| `--color-border-strong` | `#587B7B` | Secondary button and input borders |
| `--color-ink` | `#E6EAEA` | Headings and primary text |
| `--color-accent` | `#FF8349` | Primary action and progress indicator |
| `--color-link` | `#A1CDD8` | Links and keyboard focus |
| `--color-ink-active` | `#FFA57A` | Primary CTA hover/active |
| `--color-body` | `#CBD9D8` | Running copy and form labels |
| `--color-muted` | `#9FB5B4` | Secondary text, timestamps, metadata (contrast ≥ 4.5:1 on `#152528` and `#0F1C1E`) |
| `--color-on-primary` | `#152528` | Primary button text |
| `--color-credit` / `--color-credit-bg` | `#8ED5BD` / `#1F3B34` | Positive ledger entries (`Crédito`) |
| `--color-debit` / `--color-debit-bg` | `#FF968B` / `#3D2A2B` | Negative entries (`Débito`) and error alerts |
| `--color-notice` / `--color-notice-bg` / `--color-notice-border` | `#FFCCA9` / `#302925` / `#644638` | Simulation disclaimer (full 1px border) |

## Typography

- **Family:** `'Inter Variable', Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif` (self-hosted via `@fontsource-variable/inter`).
- **Tabular numbers:** `font-variant-numeric: tabular-nums` on every monetary amount, running balance, and timestamp.
- **Scale:**
  - Page heading (`h1`): `1.75rem` (28px), weight `600`, line-height `1.2`, letter-spacing `-0.025em`.
  - Balance display: `2.25rem` (36px), weight `600`, line-height `1.1`, letter-spacing `-0.03em`.
  - Section heading (`h2`): `1.125rem` (18px), weight `600`, line-height `1.35`.
  - Body / inputs: `0.9375rem` (15px) – `1rem` (16px), weight `400`, line-height `1.5`, measure `65–75ch`.
  - Controls / nav links: `0.875rem` (14px), weight `500–600`.
  - Metadata / captions: `0.8125rem` (13px), weight `400–500`.

## Spacing, Radius & Elevation

- **Spacing unit:** `4px` (`0.25rem`). Major page padding: `32px` desktop / `16px` mobile. Card padding: `24px` (`32px` on primary panels).
- **Container max-width:** `1056px` centered.
- **Radius:** `10px` (`--radius-md`) for buttons, inputs, alerts, and notices; `18px` (`--radius-lg`) for cards; `9999px` for small status tags.
- **Elevation:** Cards combine a full `1px solid var(--color-border)` outline with `--shadow-card` for depth.

## Motion

- **Archetype:** Corporate / restrained. `--ease-standard` (`cubic-bezier(0.2, 0, 0, 1)`) and `--ease-enter` drive route changes, the segmented control and the landscape.
- **Ported presets:** curves, durations and keyframe values come from the animation catalog of [BamboUI](https://github.com/Scrakk-Team/bamboui) (Apache-2.0), rewritten as CSS. No BamboUI code, React Bits component or npm dependency is included.

| Curve token | Value |
|---|---|
| `--ease-out-cubic` | `cubic-bezier(0.33, 1, 0.68, 1)` |
| `--ease-out-back` | `cubic-bezier(0.34, 1.56, 0.64, 1)` |
| `--ease-in-cubic` | `cubic-bezier(0.32, 0, 0.67, 0)` |
| `--ease-ripple` | `cubic-bezier(0.16, 1, 0.3, 1)` |

| Preset | Timing | Movement | Use |
|---|---|---|---|
| `fade_up` | 260ms (220ms on example amounts) | rise 10px | `.reveal`, amounts in the entry example |
| `stagger_up` | 320ms, 30ms steps, 210ms cap | rise 12px from scale 0.98 | statement rows and audit cells (`.stagger-up`; items after the 8th start at once) |
| `glass_reveal` | 300ms | scale 0.97 to 1 (0.95 in the original) | main panels (`.glass-reveal`) |
| `pop_in` | 280ms, `out_back` | scale 0.86 and 4px | success icon, with the drawn check |
| `slide_in` | 240ms | from 10px left | the display name field and inline validation (`.slide-in`) |
| `scale_fade` / `dismiss` | 240ms / 180ms | scale 0.93 in, 0.95 out | confirmation toast |
| `shake` | 380ms | 7px, damped | error alerts |
| `press_compress` | 110ms | scale 0.95 and 1.5px down | every button and link control |
| `hover_nudge` | 160ms | 3px right | the icon inside a button; the button itself never moves on hover |
| `tap_pop` | 210ms | scale 1.08 at 38% | selected chips and icon button glyphs |
| `ripple_expand` | 620ms | 10px ring that fades out | buttons, on release |

- **Focal moment:** changing the amount in the entry example tilts the balance beam and lets it settle level (`-1.8deg`, `0.9deg`, `0deg` in `360ms`). The debit and credit text changes at once; amounts are never interpolated.
- **Transfer steps:** each progress bar fills from left to right in `260ms`.
- **Pointer sheen:** `appSurfaceSheen` (original code, MIT like the rest of the project) moves a faint cyan highlight behind card content. It reacts to a mouse only and sets `--sheen-x`, `--sheen-y` and `--sheen-on` through CSSOM, so the CSP needs no `'unsafe-inline'`. Landscape parallax stays within `7px` horizontally and `4px` vertically.
- **Reduced motion:** under `prefers-reduced-motion: reduce` all movement stops, including keyframes, press scaling, stagger, parallax and sheen. Color, background, border and opacity feedback stays at `120ms ease-out`, and the spinner becomes a still ellipsis. Transform resets are scoped to interactive elements because the skip link, the segmented control and the landscape are positioned with transforms.

## Layout & Responsive Behavior

- **Top bar:** `68px` height on `#152528` with `1px` bottom border, clean wordmark left, single-row navigation right (wraps gracefully on `< 768px` without horizontal overflow).
- **Touch targets:** minimum `40px` height on buttons and inputs (`44px` preferred on mobile CTAs).
- **Breakpoints:** desktop `≥ 768px`, mobile `< 768px` (single-column stack, statement rows reflow cleanly without horizontal page scroll).

## Accessibility

- Skip-to-content link targeting `#main-content`.
- Visible `2px solid #A1CDD8` `:focus-visible` outline (`outline-offset: 2px`).
- Never communicate debit vs. credit by color alone: pair sign (`+` / `−`) with explicit screen-reader/visible label (`Crédito` / `Débito`).
- Explicit `<label for="...">` on every input, `aria-live="polite"` on dynamic status/error messages, `aria-busy="true"` during loading states.
