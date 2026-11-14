# Cursor

[Cursor](https://cursor.com/cli) as an AI provider for Consulo.

Chats run through the Cursor command line (`agent acp`), one long-lived process per account speaking the
[Agent Client Protocol](https://agentclientprotocol.com/) over standard input and output. The sessions Cursor keeps for
the project show in the chat tree, the titles it generates name the chats, and its models - with their efforts - are
the ones of the account. Plans of the plan mode show in the answer, and questions and permissions of the agent are
answered in the AI Chat tool window. Sign in with `agent login`, or from the settings of the AI account.

Changing the model or the effort of a chat changes the default of the command line too - Cursor keeps them in
`~/.cursor/cli-config.json`.
