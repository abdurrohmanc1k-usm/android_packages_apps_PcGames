# PcGames: notes for agents

- No Android build here (`m`, `lunch`, soong, ninja). Check with `tools/typecheck.sh`; keep JVMs at -Xmx1.5g or
  less.
- The owner asked for no tests in this project (overrides the global TDD rule). Keep the pure logic in `core/`
  anyway (game list, cover colors, replay buffer and plan); `src/` reads the device and draws.
- Names start with an English verb or prefix. Tables over if/else (`ART_READERS`, `INTENTS`, `ACTIONS`,
  `STATUS_TEXTS`, `controllerKeys`).
- UI text: pt-BR in `res/values-pt`, English in `res/values`; what happened and what to do, no em dash, no
  design explanations.
- The design is original: never copy another console's or desktop's look.
- The providers this app reads (`LinuxGamesProvider` in PcWayland, `ProfilesProvider` in PcKeyMapper) are
  contracts: change them together with `GameSources` and the READMEs.
- README in English, ending with the Credits section. Commits: no AI attribution lines.
