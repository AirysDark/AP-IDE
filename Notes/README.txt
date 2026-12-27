PUPII PROJECT MEMORY
====================

Purpose
-------
This directory in AirysDark/AP-IDE, branch main, is Pupii's canonical persistent
memory for AP-IDE application development:
https://github.com/AirysDark/AP-IDE/tree/main/Notes

The AP-IDE repository is the single source of truth for application decisions,
verified development state, handover context, blockers, and next steps. Do not
use AirysDark/AP-IDE-Plugin/notes as project memory; those files are only for
instruction-package maintenance and validation.

Rules
-----
- Before substantive work, read this index, session-ledger.txt, and relevant
  topic notes; read old-agent-notes.txt on first use in a new agent session.
- Verify mutable facts against current AP-IDE source, tests, and CI.
- Keep notes topic-focused, concise, and useful without the original chat.
- Record confirmed findings, evidence, decisions, tests, blockers, and next steps.
- Mark uncertain or outdated claims explicitly.
- Never store credentials, tokens, passwords, private keys, cookies, or secrets.
- Update this index when AP-IDE topic notes are added, renamed, or removed.
- Append dated entries to log.txt after meaningful AP-IDE development work.
- Fetch modified notes back from GitHub to verify persistence.

Note index
----------
- log.txt — Append a brief dated entry after meaningful AP-IDE work; summarize
  changes, checks/evidence, blockers, and the next action.
- session-ledger.txt — Current verified AP-IDE development snapshot, validation
  evidence, blockers, and next concrete action.
- old-agent-notes.txt — AP-IDE engineering priorities and continuity constraints.
- elevenlabs-mcp.txt — Existing integration reference notes; consult only when
  the user explicitly asks about that integration.
