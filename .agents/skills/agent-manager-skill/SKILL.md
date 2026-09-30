---
name: agent-manager-skill
description: >-
  Provides workflows for managing, orchestrating, spawning, tracking, and coordinating AI subagents and background tasks.
  Use when delegating complex tasks to subagents, executing background processes, managing multi-agent workflows, monitoring task statuses, or synthesizing results across parallel agent executions.
---

# Agent Manager Skill

This skill provides operational patterns for spawning, managing, and orchestrating subagents and background tasks within agentic development environments.

---

## 🤖 Core Responsibilities

1. **Task Decomposition & Subagent Delegation**:
   - Break large, complex tasks into isolated, independent sub-tasks.
   - Assign clear, highly specific prompts with explicit inputs, constraints, and success criteria to each subagent.
2. **Lifecycle & Status Monitoring**:
   - Track active background tasks (`run_command` async, persistent terminals, background timers).
   - Silently inspect task outputs upon completion without polling loops.
3. **Result Synthesis & Integration**:
   - Validate subagent deliverables against empirical evidence (build/test commands).
   - Synthesize findings into coherent summaries for the user.

---

## 📋 Subagent Delegation Workflow

```mermaid
graph TD
  A["Define Sub-Task & Scope"] --> B["Spawn Subagent / Background Process"]
  B --> C["Monitor & Receive Notification"]
  C --> D["Inspect Output & Verify Quality"]
  D --> E["Synthesize & Merge Deliverable"]
```

### 1. Specifying Clear Prompts
When spawning or delegating work to a subagent:
- **Include Full Context**: Provide exact file paths, relevant line ranges, and target goals.
- **Set Grounding Rules**: Direct the subagent to read source code and verify build/test status rather than guessing.
- **Specify Output Format**: Request clear, structured output or artifacts.

### 2. Background Task Management Guidelines
- **Avoid Polling**: Do not execute repetitive loop queries to check on background jobs. Allow reactive notifications to resume execution.
- **Process Cleanup**: Ensure long-running daemon processes are tracked and terminated cleanly when work completes.
- **Log Verification**: Inspect un-truncated logs (`view_file` or terminal outputs) before confirming task completion.
