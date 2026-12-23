# The web app

Your training in the browser, served by [Liora's home server](../docs/server.md): the week, history, routines, progress,
exercises and body, to look at and to edit, and the server's own page. TypeScript, React and Vite, with charts and
styles of its own and nothing else.

```sh
npm install
npm run dev        # with made-up training, no server needed; it shows the editors but saves nothing
npm run check      # types, formatting and tests; part of ./gradlew check
npm run build      # what the server carries; Gradle does this by itself (:web:site)
npm run sources    # takes the app's icons and the made-up training's exercises anew (tools/sources.mjs)
```

`./gradlew :server:preview` shows it on a real server with made-up training, at http://localhost:5480 (password
"preview preview"); `--args="empty"` is a new server, `--args="3"` three years of training.

- **The server does the thinking.** Records, stalls, goals and sums come from the rules the phone uses
  (`server/…/web`, `/app/*`), so both always say the same. The pages only show them.
- **`src/data/types.ts`** is what the server answers. A server test (`WebTypesTest`) compares the two.
- **Values arrive as they're stored** (kg, m, s). `Words` turns them into the user's units and language.
- **Pictures of exercises** come with the answers as addresses on the server (`picture` is small, for lists; `pictures` are
  the big ones). It gets them from the catalog's repository and keeps them; made-up training loads them from there.
- **Changes** are what agents do it with: `useHands().change('edit_exercise', { … }, said)` posts to `/app/do/<operation>`,
  says how it went, and offers to undo it. What the server refuses comes with a reason, which the page has words for
  (`declined` in the texts). Weights and lengths are sent as they're written, with their unit.
- **The editors** hold a draft (`src/data/editing.ts`, tested in `test/`) and send the whole of it, with the version it
  was opened at: if that's outdated, the page asks before it saves over it.
- **Texts** are in `src/texts`, English and German, both complete or it doesn't compile.
