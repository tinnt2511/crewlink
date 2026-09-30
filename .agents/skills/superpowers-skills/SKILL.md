---
name: superpowers-skills
description: >-
  Provides structured software engineering methodology inspired by the Superpowers agent framework.
  Use when undertaking complex coding tasks, feature implementations, debugging, refactoring, or multi-step architecture to enforce Test-Driven Development (TDD), systematic root cause analysis, disciplined brainstorming, and subagent orchestration.
---

# Superpowers Skills Methodology

This skill provides an overarching software engineering workflow designed to maximize rigor, reliability, and precision during coding and development.

---

## 🚀 Core Pillars of Superpowers

### 1. Disciplined Planning & Brainstorming
- **Never rush into code.** Always understand requirements, state invariants, edge cases, and architectural context first.
- Break large problems into small, atomic, verifiable steps.
- Create explicit design notes or plans before editing files.

### 2. Test-Driven Development (TDD)
- **Red → Green → Refactor**:
  1. Write failing automated tests (unit/integration/widget) that precisely describe desired behavior.
  2. Run the test suite and confirm the test fails for the expected reason (Red).
  3. Write minimal code to pass the test cleanly (Green).
  4. Refactor for clarity, performance, and DRY principles without altering behavior.

### 3. Systematic Root Cause Debugging
- **Empirical Diagnostics Only**: Never guess root causes or patch symptoms.
- Inspect un-truncated stack traces, logs, and state objects.
- Isolate failures with reproduction test cases before mutating code.

### 4. Subagent & Workflow Orchestration
- Delegate specialized sub-tasks (e.g. static analysis, accessibility review, specialized security audit) to focused, domain-specific agents or subagent tasks when needed.
- Verify subagent outputs against ground-truth logs before merging changes.

---

## 🛠 Action Checklist

When initiating a complex feature or bugfix:

```mermaid
graph TD
  A["1. Brainstorm & Requirements"] --> B["2. Write Failing Test (Red)"]
  B --> C["3. Implementation Code"]
  C --> D["4. Verify Test Passes (Green)"]
  D --> E["5. Refactor & Code Quality Check"]
```

1. **Verify Contracts**: Check method signatures, imports, and parameters across the entire invocation tree.
2. **Execute Tests**: Always run test/build commands to empirically confirm zero regressions.
3. **Clean Commit Boundaries**: Ensure concise, readable code changes with proper documentation preservation.
