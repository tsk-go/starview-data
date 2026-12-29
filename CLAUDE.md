# This repo is public (owner, Dec 29)

Never write the owner's own words here - not in this file, code comments, docs, tests, commit messages or release notes.
Give the reason instead, in a few plain technical words. No places, road names, addresses, coordinates or people either;
made-up ones in tests. The same in tsk-go/openpilot. What he said stays in the chat and the private project docs.

# Commits

- Every commit is authored and committed as `tsk-go <cmc686@gmail.com>`.
- Never mention Claude or Anthropic in commits: no `Co-Authored-By` trailer, no session links, no attribution lines.
- Commit messages (owner, Dec 28): short and plain, the way a person types them - one simple title, a second line only when it's
  really needed. No long explanations; details go in this file.
- Every commit is signed with one of the owner's two SSH signing keys - no other key - so GitHub shows it as Verified.
  Both are Signing Keys on the tsk-go account, the same two as tsk-go/openpilot:
  - main key: private key in the environment variable `GIT_SIGNING_KEY_B64` (Claude Code cloud sessions), written to
    `~/.ssh/claude_signing`; fingerprint `SHA256:ituxS1NO/VJowXXhvOv/nUdnZQYSQkHbkSL4fQIDC2E`.
  - "StarView chat" key: `~/.ssh/chat_signing` in the owner's claude.ai StarView chat workspace (no environment
    variables there); fingerprint `SHA256:W5HYjuUyKm4g6UWYUJfwsNy6nvXz7n5hdxyj2Xt5iBo` (since Dec 11: the chat's first key,
    `SHA256:98d19r36BEJtwbf8sddMlMqnjrmEf1dEHMqNcT3u9ww`, was lost when its workspace was reset; see tsk-go/openpilot's CLAUDE.md).
  The cloud environment's global git config signs with its own key (`gpg.ssh.program /tmp/code-sign`), which GitHub
  shows as Unverified, so this repo needs its own config.
- `.claude/hooks/session-start.sh` sets that up at every cloud session start (SessionStart hook in
  `.claude/settings.json`): the main key when `GIT_SIGNING_KEY_B64` is set, else `~/.ssh/chat_signing` if it is
  exactly the chat key; `~/.ssh/allowed_signers` holds both. Its message in the session context says which key it
  uses. If it didn't run (this repo was added to a session that started in another repo, or the chat), run it by hand:
  `CLAUDE_CODE_REMOTE=true .claude/hooks/session-start.sh`.
- Before every commit, check `git config gpg.ssh.program` is `ssh-keygen` and `ssh-keygen -lf` of the key in
  `git config user.signingkey` prints one of the two fingerprints; after it, check `git log -1 --format=%GK` shows
  that same one. If neither key is there, or a key doesn't match, the hook blocks commits here
  (`gpg.ssh.program false`): don't work around it, don't commit or push - tell the owner.
