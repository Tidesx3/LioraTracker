# The web app

Your training in the browser, served by [Liora's home server](../docs/server.md): the week, history, progress,
exercises and body. TypeScript, React and Vite, with charts and styles of its own and nothing else.

```sh
npm install
npm run dev        # with made-up training, no server needed
npm run check      # types and formatting; part of ./gradlew check
npm run build      # what the server carries; Gradle does this by itself (:web:site)
npm run sources    # takes the app's icons and the made-up training's exercises anew (tools/sources.mjs)
```

`./gradlew :server:preview` shows it on a real server with made-up training, at http://localhost:5480 (password
"preview preview"); `--args="empty"` is a new server, `--args="3"` three years of training.

- **The server does the thinking.** Records, stalls, goals and sums come from the rules the phone uses
  (`server/…/web`, `/app/*`), so both always say the same. The pages only show them.
- **`src/data/types.ts`** is what the server answers. A server test (`WebTypesTest`) compares the two.
- **Values arrive as they're stored** (kg, m, s). `Words` turns them into the user's units and language.
- **Texts** are in `src/texts`, English and German, both complete or it doesn't compile.
