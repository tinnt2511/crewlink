---
name: uiux-designer
description: >-
  Provides end-to-end User Interface (UI) and User Experience (UX) design guidance.
  Use when designing user journeys, information architecture, wireframes, visual design systems, micro-interactions, accessibility standards, and responsive web/mobile applications.
---

# UI/UX Designer Skill

This skill provides comprehensive UI/UX design workflows, human-centered design principles, and visual design standards for building intuitive, beautiful, and accessible digital products.

---

## 🎨 Core UX Principles

### 1. User Journey & Information Architecture
- **Clear Visual Hierarchy**: Ensure primary actions stand out immediately (dominant visual weight).
- **Fitts's Law**: Make primary interactive elements (buttons, inputs) comfortably clickable/tappable with adequate touch target size (min `44x44px`).
- **Hick's Law**: Reduce cognitive load by grouping choices, progressive disclosure, and smart defaults.
- **Feedback & State Clarity**: Provide explicit states for every interaction:
  - *Default*, *Hover*, *Focus-visible*, *Active/Pressed*, *Disabled*, *Loading*, *Error*, *Success*.

---

## 💅 UI & Visual Design System

### 1. Color System Architecture
Define semantic variables for light and dark modes:
- **Primary / Brand**: Dominant interactive color.
- **Surfaces & Elevation**: Layered neutral shades (`bg-base`, `bg-surface`, `bg-overlay`) to create depth without relying solely on heavy shadows.
- **Semantic Feedback**: Success (green/emerald), Warning (amber), Danger (rose/red), Info (sky/cyan).

### 2. Typography & Layout Systems
- **Fluid Scale**: Establish dynamic font sizing (`clamp()`) for responsive headers.
- **Line Height & Spacing**: 
  - Body text line height: `1.5` to `1.6`.
  - Headings line height: `1.1` to `1.25`.
  - Spatial Grid: Stick to an 8-point spatial grid (`8px`, `16px`, `24px`, `32px`, `48px`, `64px`).

### 3. Motion & Micro-Interactions
- Use natural easing functions: `cubic-bezier(0.16, 1, 0.3, 1)` or `ease-out`.
- Keep transition durations fast: `150ms` to `250ms` for micro-interactions, `300ms` for larger layout shifts.

---

## ♿ Accessibility (a11y) & UX Quality Assurance

- **Color Contrast**: Minimum contrast ratio of 4.5:1 for standard text, 3:1 for large text and key UI components (WCAG AA).
- **Keyboard Navigation**: Logical tab order, clear focus rings (`outline: 2px solid var(--accent)`), trap focus in active modals.
- **Screen Reader Support**: Use proper ARIA attributes (`aria-expanded`, `aria-controls`, `aria-live`, `aria-describedby`).
