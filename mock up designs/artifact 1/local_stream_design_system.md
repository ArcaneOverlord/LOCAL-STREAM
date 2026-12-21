---
name: "Local Stream — Precision Obsidian"
description: "A crisp, minimal dark-mode design system for Local Stream's SAF-backed Android HTTP/HTTPS server."
---

## Overview

Local Stream is built for privacy-conscious Android power users, developers, and media sharers who want total control over local network file sharing without cloud intermediaries or broad storage permissions. The interface feels like a precision network instrument: calm, legible, and free of decorative clutter. Every surface is dark slate-ink to conserve OLED power while avoiding pure-black text halation, paired with luminous lime for live server states and sky blue for network endpoints.

## Colors

The palette pairs a deep slate-ink canvas with luminous lime for primary server controls and sky blue for network addresses and active stream indicators.

- **Primary:** Luminous lime signals active server state, primary toggles, and confirmed share actions.
- **Secondary:** Sky blue highlights LAN/Hotspot IP addresses, ports, and active client connections.
- **Surfaces:** Tonal steps from `#0C0E12` to `#282A2E` separate cards and interactive strips without heavy shadows.
- **Error:** Soft coral `#FFB4AB` communicates blocked requests, revoked permissions, and server faults.

```yaml
colors:
  primary: "#CCFF80"
  on-primary: "#213600"
  primary-container: "#A3E635"
  on-primary-container: "#416400"
  secondary: "#7BD0FF"
  on-secondary: "#00354A"
  secondary-container: "#00A6E0"
  on-secondary-container: "#00374D"
  tertiary: "#FEE7FF"
  on-tertiary: "#462153"
  tertiary-container: "#F3C1FF"
  on-tertiary-container: "#734B80"
  error: "#FFB4AB"
  on-error: "#690005"
  error-container: "#93000A"
  on-error-container: "#FFDAD6"
  background: "#111317"
  on-background: "#E2E2E8"
  surface: "#111317"
  surface-dim: "#111317"
  surface-bright: "#37393E"
  surface-container-lowest: "#0C0E12"
  surface-container-low: "#1A1C20"
  surface-container: "#1E2024"
  surface-container-high: "#282A2E"
  surface-container-highest: "#333539"
  on-surface: "#E2E2E8"
  surface-variant: "#424936"
  on-surface-variant: "#C2CAB0"
  outline: "#8C947C"
  outline-variant: "#424936"
  inverse-surface: "#E2E2E8"
  inverse-on-surface: "#2F3035"
  inverse-primary: "#446900"
```

## Typography

A three-family pairing separates geometric clarity from technical telemetry. **Afacad Flux** gives headlines a calm, architectural presence. **Instrument Sans** keeps navigation, labels, and policy controls crisp at small mobile sizes. **Source Code Pro** renders IP addresses, ports, byte throughput, and API keys in aligned tabular figures.

```yaml
typography:
  display-lg:
    fontFamily: "Afacad Flux"
    fontSize: 36px
    fontWeight: 600
    lineHeight: 42px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Afacad Flux"
    fontSize: 28px
    fontWeight: 600
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Afacad Flux"
    fontSize: 24px
    fontWeight: 600
    lineHeight: 30px
    letterSpacing: -0.2px
  headline-md:
    fontFamily: "Afacad Flux"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 26px
    letterSpacing: 0px
  title-lg:
    fontFamily: "Instrument Sans"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0px
  title-md:
    fontFamily: "Instrument Sans"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  body-lg:
    fontFamily: "Instrument Sans"
    fontSize: 15px
    fontWeight: 400
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 18px
    letterSpacing: 0.1px
  label-lg:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.2px
  label-sm:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 14px
    letterSpacing: 0.3px
  mono-md:
    fontFamily: "Source Code Pro"
    fontSize: 13px
    fontWeight: 500
    lineHeight: 18px
    letterSpacing: 0px
  mono-sm:
    fontFamily: "Source Code Pro"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Mobile screens use a single-column fluid grid with 16px horizontal page margins and a strict 4px/8px spacing rhythm. Content blocks are separated by 12px–16px vertical gaps and crisp 1px dividers rather than nested card boxes.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 16px
```

## Elevation & Depth

Hierarchy relies on tonal surface steps and subtle 1px hairline borders (`outline-variant` at low opacity) instead of drop shadows or blur effects. The base canvas sits at `surface`, primary cards at `surface-container-low`, interactive rows at `surface-container`, and elevated sheets at `surface-container-high`.

## Shapes

A precision-instrument shape language keeps corners crisp and disciplined: 8px for primary cards and action buttons, 12px for the hero server control panel, and full pills exclusively for compact permission badges and status indicators.

```yaml
rounded:
  sm: 4px
  DEFAULT: 8px
  md: 10px
  lg: 12px
  xl: 16px
  full: 9999px
```

## Motion & Micro-interaction

Interactions are immediate and mechanical. Server power state transitions and button presses complete within 120ms using an ease-out curve; sheets and overlays enter smoothly over 220ms. Nothing pulses or animates purely for decoration.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

Copy is concise, technical, and direct. Use sentence case for headings, labels, and buttons. Refer to shared directories as **Shares**, authentication tokens as **Keys**, and incoming client traffic as **Logs**. Action buttons name the exact outcome (`Start Server`, `Stop Server`, `Show QR`, `Add Folder`). Numeric metrics, timestamps, and network addresses always use tabular monospace figures.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **List** → `@components/list.html` — `list-single`, `list-two-line`, `list-leading-icon`, `list-trailing-action`, `list-interactive`, `list-interactive-2`
- **Typography** → `@components/typography.html` — `typography-display`, `typography-body`, `typography-label`
