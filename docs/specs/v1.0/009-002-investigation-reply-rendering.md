# 009-002 - Investigation Reply Rendering

## Goal

Help investigators read technical analysis in assistant replies without having to interpret formatting syntax.

## Requirements

**Message display**

- Display user messages as plain text with their original spacing and line breaks.
- Render assistant replies as they stream in, using the accumulated text in arrival order.
- Apply the same formatting to complete replies and saved session history.
- Render the saved portion of interrupted and failed replies.
- Keep plain text readable when the model returns no Markdown.

**Markdown**

- Distinguish heading levels and separate paragraphs with consistent spacing.
- Support bold, italic, and strikethrough text.
- Support ordered, unordered, and nested lists.
- Support block quotes, horizontal rules, links, and tables.
- Give inline code a monospace font and a distinct background.
- Preserve indentation, spaces, and line breaks in fenced code blocks.
- Treat formatting syntax inside code as literal text.

**Math**

- Render inline math delimited by `$...$` within the surrounding sentence.
- Render display math delimited by `$$...$$` on a separate line.
- Show the original expression when a formula cannot be parsed.

**Responsive layout**

- Wrap long prose within the message on phones and desktops.
- Allow wide code blocks, tables, and display equations to scroll horizontally within their own bounds.

## Constraints

- Treat all model output as untrusted input.
- Display raw HTML as text.
- Block executable link protocols, including `javascript:`.
- Prevent replies from loading external images automatically.
- Keep the conversation usable when formatting is incomplete or invalid.
- Keep rendering in the browser without changing the API or database schema.
- Preserve the original message text in storage and model context.
- Exclude syntax highlighting, copy buttons, Mermaid diagrams, source view, and message export.

## Acceptance Criteria

- [ ] A saved reply containing `### 核心问题诊断` displays a heading without the leading hashes.
- [ ] A nested list retains its hierarchy and shows bold, italic, and struck-through phrases.
- [ ] A reply with a quote, a horizontal rule, and an HTTPS link displays each as a distinct element.
- [ ] A Markdown table displays its headers above the corresponding data cells.
- [ ] Inline SQL stands out from surrounding Chinese and English prose.
- [ ] Fenced SQL and Java samples preserve whitespace and literal formatting characters.
- [ ] The expression `$184 \times 7.5 \approx 1{,}380$` displays inline with multiplication and approximation symbols.
- [ ] A display equation appears on its own line.
- [ ] An invalid formula remains visible as source text while the rest of the reply renders.
- [ ] A user message containing `**SQL**` retains both pairs of asterisks.
- [ ] A reply split across stream events remains readable before closing delimiters arrive.
- [ ] A completed streamed reply has the same formatting after reload.
- [ ] Reopening a read-only session formats existing replies without another model call.
- [ ] Saved partial replies remain visible after a stop or provider failure.
- [ ] A script tag appears as text and runs no code.
- [ ] A Markdown link with a `javascript:` destination cannot execute code.
- [ ] A remote image reference causes no browser request to the image host.
- [ ] Wide code, tables, and display equations scroll independently without widening the page on phones or desktops.
