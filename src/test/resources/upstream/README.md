# Vendored upstream

`system.mjs` and `index.mjs` are the unmodified ESM build of npm
`alien-signals@3.2.1` (MIT, LICENSE alongside). They are here so
`DifferentialTest` can execute the reference implementation and compare it
against this port, rather than comparing against a hand-transcription of it.

Refresh with:

    npm pack alien-signals@3.2.1
