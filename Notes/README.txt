PUPII PROJECT MEMORY
====================

Purpose
-------
This directory in the GitHub repository AirysDark/AP-IDE-Plugin (branch main) is
Pupii's canonical persistent project memory. The remote files must be checked
before every task and updated on GitHub after meaningful work. Local-only notes
or chat history do not replace this repository memory.

Rules
-----
- Verify mutable facts against the current repository and CI.
- Keep notes topic-focused, concise, and useful without the original chat.
- Record confirmed findings, evidence, decisions, tests, blockers, and next steps.
- Mark uncertain or outdated claims explicitly.
- Never store credentials, tokens, passwords, private keys, cookies, or secrets.
- Update this index when note files are added, renamed, or removed.
- Keep notes for this plugin separate from notes belonging to other projects.

Note index
----------
- log.txt — Append a brief dated entry after every meaningful task/work session;
  summarize changes, checks/evidence, blockers, and the next action.
- session-ledger.txt — Current development snapshot, last completed work,
  validation evidence, blockers, and next concrete action. Refresh after
  meaningful development; use topic notes for detailed findings.
- old-agent-notes.txt — Previous AI agent handover: dependency resolution,
  driver/MAX investigation constraints, Bluetooth serial plan, repository
  boundaries, and continuity rules. Read on first use in each new session.
- elevenlabs-mcp.txt — Canonical ElevenLabs MCP source, Railway deployment settings,
  authentication caveats, and verification status.
