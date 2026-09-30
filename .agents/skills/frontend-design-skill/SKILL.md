---
name: frontend-design-skill
description: >-
  Provides guidance and principles for distinctive, production-grade frontend web design.
  Use when creating or modifying user interfaces, landing pages, dashboards, components, or web apps to avoid generic AI defaults (e.g. basic card grids, default system fonts, overused purple gradients) and enforce strong visual hierarchy, typography, spatial layouts, accessibility, and modern interactive polish.
---

# Frontend Design Skill

This skill equips the agent with guidelines, design patterns, and workflows to engineer visually stunning, highly intentional, and production-grade frontend interfaces.

---

## Core Philosophy & Design Anti-Patterns

### ❌ Avoid "AI Slop" & Generic Defaults
When building UI, **never default to the statistical middle**:
- **No repetitive 3-column card layouts** with standard icons on top.
- **No generic purple-to-blue gradients** (`#6366f1` to `#8b5cf6`) on dark backgrounds.
- **No default browser fonts** or unconfigured system font stacks without intentional pairing.
- **No generic color placeholders** or unstyled inputs.

---

## 🎨 4-Step Design Workflow

### Step 1: Define an Aesthetic Thesis & Persona
Before writing code, commit to a clear design direction suited to the product domain:

| Aesthetic | Character & Best For | Key Visual Cues |
| :--- | :--- | :--- |
| **Editorial Minimalist** | Media, Blogs, High-end SaaS | Large display serif/sans typography, high contrast, wide margins, rule lines |
| **Industrial / Tech Utilitarian** | Developer tools, Analytics, Security | Monospace accents, dense data density, crisp borders (`1px solid var(--border)`), status badges |
| **Dark Luxury** | FinTech, AI tools, Web3, Creative | Deep charcoal/obsidian tones, glassmorphism (`backdrop-filter`), subtle metallic gradients |
| **Modern Kinetic** | Consumer apps, Marketing landing pages | Micro-interactions, vibrant accent pops, dynamic hover effects, smooth CSS transitions |

### Step 2: Establish a Distinctive Design System
Create CSS Custom Properties (variables) in `index.css` or global stylesheet for:

1. **Typography Pairings** (via Google Fonts or CSS font imports):
   - **Display / Headings**: *Outfit*, *Syne*, *Space Grotesk*, *Cabinet Grotesk*, *Playfair Display*
   - **Body / Interface**: *Inter*, *Plus Jakarta Sans*, *DM Sans*, *JetBrains Mono* (for code/numbers)
2. **Color System (Curated HSL Palette)**:
   - Primary, Secondary, Surface, Border, Background, Accent.
   - High-contrast text (`color: var(--text-primary)`) ensuring WCAG AA / AAA compliance.
3. **Spatial Rhythm & Scale**:
   - Spacing scale: `4px`, `8px`, `12px`, `16px`, `24px`, `32px`, `48px`, `64px`.
   - Explicit border radii: sharp (`2px`), subtle (`6px`), rounded (`12px`), or pill (`9999px`).

### Step 3: Implement Dynamic Layouts & Component Patterns
- **Asymmetrical & Hero Layouts**: Combine dominant visual focal points with structured offset content.
- **Interactive Polish**:
  - Smooth transitions (`transition: transform 0.2s cubic-bezier(0.16, 1, 0.3, 1), box-shadow 0.2s ease`).
  - Active button scales (`transform: scale(0.98)`).
  - Glassmorphic panels with subtle inset shadows and `backdrop-filter: blur(12px)`.

### Step 4: Quality & Accessibility Audit
- **Accessibility (a11y)**: Visible `:focus-visible` outlines, semantic HTML tags (`<main>`, `<nav>`, `<header>`, `<article>`), proper ARIA labels.
- **Responsive Adaptability**: Flexbox and Grid with `@media (max-width: ...)` adjustments for mobile, tablet, and desktop views.

---

## 🛠 Usage Example

When building any HTML/CSS/JS or React component, structure the styling tokens first:

```css
:root {
  --bg-main: #090d16;
  --bg-card: rgba(255, 255, 255, 0.03);
  --border-subtle: rgba(255, 255, 255, 0.08);
  --accent-primary: #38bdf8;
  --text-main: #f8fafc;
  --text-muted: #94a3b8;
  --font-heading: 'Plus Jakarta Sans', sans-serif;
  --font-body: 'Inter', sans-serif;
}
```
