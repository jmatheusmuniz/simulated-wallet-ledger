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

- **Archetype:** Corporate / restrained (`cubic-bezier(0.2, 0, 0, 1)`).
- **Durations:** `160ms` for hover/press/focus feedback; `220ms` for state reveals and tab transitions. Route slides last `280ms`. Pointer parallax moves the landscape by at most `7px` horizontally and `4px` vertically.
- **Accessibility:** disable transitions and animations under `@media (prefers-reduced-motion: reduce)`.

## Layout & Responsive Behavior

- **Top bar:** `68px` height on `#152528` with `1px` bottom border, clean wordmark left, single-row navigation right (wraps gracefully on `< 768px` without horizontal overflow).
- **Touch targets:** minimum `40px` height on buttons and inputs (`44px` preferred on mobile CTAs).
- **Breakpoints:** desktop `≥ 768px`, mobile `< 768px` (single-column stack, statement rows reflow cleanly without horizontal page scroll).

## Accessibility

- Skip-to-content link targeting `#main-content`.
- Visible `2px solid #A1CDD8` `:focus-visible` outline (`outline-offset: 2px`).
- Never communicate debit vs. credit by color alone: pair sign (`+` / `−`) with explicit screen-reader/visible label (`Crédito` / `Débito`).
- Explicit `<label for="...">` on every input, `aria-live="polite"` on dynamic status/error messages, `aria-busy="true"` during loading states.
