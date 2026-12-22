# EditPro

A tablet video editor built for keyboard and mouse first.

**Status: early.** Only the effect format and its loader exist so far.

## Effects are JSON

Transitions and looks are plain JSON files in `app/src/main/assets/effects/`. Any agent or person
can write one; the app validates it and either loads it or reports exactly what is wrong.

A transition picks one of the shapes the renderer knows (`plane`, `cube`, `fold`, `page`, `shards`)
and animates it with a camera move. A look is a grade. JSON cannot introduce new geometry — that
would mean running arbitrary code from a file.

**Making one?** Read [AGENTS.md](AGENTS.md) — it is the complete specification, written for a
language model, including every validation message the app can produce.

See any file under `app/src/main/assets/effects/` for the shape, and
`app/src/test/java/com/editpro/effects/EffectParserTest.kt` for every rule that is enforced.
