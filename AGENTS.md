# Creating artifacts for EditPro

This file is written for a language model. If you are asked to make a transition, a look, or any
effect for this app, this is the complete specification. There is nothing else to read.

An artifact is **one JSON file**. You write it, the user drops it into
`app/src/main/assets/effects/`, and the app loads it at startup.

---

## The one rule that shapes everything

JSON **parameterises** geometry the renderer already implements. It cannot introduce new geometry,
new shaders, or code.

That means you choose **which shape** and **how it moves** — not what the shape is. This is
deliberate: an arbitrary file that defined its own geometry would be arbitrary code running on the
user's tablet.

The five shapes that exist: `plane`, `cube`, `fold`, `page`, `shards`.
If a request needs a shape not in that list, say so plainly. Do not invent a name — it will be
rejected.

---

## Two kinds of artifact

| `kind` | What it does | Required blocks |
| --- | --- | --- |
| `transition` | Animates between two clips | `primitive`, `layers` |
| `look` | A colour grade applied to a clip | `grade` |
| `animation` | Animates one clip using a primitive | `primitive` |

---

## Schema

Every field below is exact. Unknown fields are ignored; missing required fields are an error.

### Top level

| Field | Type | Required | Rules |
| --- | --- | --- | --- |
| `format` | string | yes | must be exactly `"editpro-effect"` |
| `version` | integer | yes | must be exactly `1` |
| `id` | string | yes | lowercase letters, digits and dashes only, 2–41 chars, must start with a letter or digit. Must be unique. |
| `name` | string | yes | 1–40 chars, shown in the UI |
| `kind` | string | yes | `transition`, `look` or `animation` |
| `durationSec` | number | no | 0.1–10. Default `0.8`. Ignored by looks. |
| `easing` | string | no | `linear`, `easeIn`, `easeOut`, `easeInOut`, `spring`. Default `easeInOut`. |
| `primitive` | string | see table | `plane`, `cube`, `fold`, `page`, `shards` |
| `camera` | object | no | see below |
| `layers` | array | transitions: yes | see below |
| `params` | object | no | any key, value must be a **number** |
| `grade` | object | looks: yes | see below |

### `camera`

Two keys, `start` and `end`. Each is:

| Field | Type | Rules |
| --- | --- | --- |
| `distance` | number | must be **greater than 0** |
| `yawDeg` | number | −360 to 360 |
| `pitchDeg` | number | −180 to 180 |

Omit `camera` entirely for a flat effect that does not move in 3D.

### `layers`

An array; a transition needs **at least one** entry.

| Field | Type | Rules |
| --- | --- | --- |
| `source` | string | `outgoing` (the clip leaving) or `incoming` (the clip arriving) |
| `face` | string | optional, default `"front"`. Meaning depends on the primitive — `front`/`back` for cube and page. |

### `grade`

| Field | Type | Range | Default |
| --- | --- | --- | --- |
| `brightness` | number | 0–300 | 100 |
| `contrast` | number | 0–300 | 100 |
| `saturation` | number | 0–300 | 100 |
| `temperature` | number | −100–100 | 0 |
| `vignette` | number | 0–100 | 0 |

100 means unchanged for brightness, contrast and saturation. Omit any you do not want to change.

---

## Complete examples

### A transition

```json
{
  "format": "editpro-effect",
  "version": 1,
  "id": "cube-spin",
  "name": "Cube Spin",
  "kind": "transition",
  "durationSec": 0.8,
  "easing": "easeInOut",
  "primitive": "cube",
  "layers": [
    { "source": "outgoing", "face": "front" },
    { "source": "incoming", "face": "back" }
  ],
  "camera": {
    "start": { "distance": 3.0, "yawDeg": 0, "pitchDeg": 0 },
    "end":   { "distance": 3.0, "yawDeg": 90, "pitchDeg": 0 }
  },
  "params": { "segments": 1 }
}
```

### A look

```json
{
  "format": "editpro-effect",
  "version": 1,
  "id": "warm-film",
  "name": "Warm Film",
  "kind": "look",
  "grade": { "brightness": 102, "contrast": 112, "saturation": 92, "temperature": 12, "vignette": 18 }
}
```

### A subtle flat animation

```json
{
  "format": "editpro-effect",
  "version": 1,
  "id": "soft-push",
  "name": "Soft Push",
  "kind": "animation",
  "durationSec": 1.2,
  "easing": "easeOut",
  "primitive": "plane",
  "camera": {
    "start": { "distance": 2.4, "yawDeg": 0, "pitchDeg": 0 },
    "end":   { "distance": 2.0, "yawDeg": 0, "pitchDeg": 0 }
  }
}
```

---

## Validation errors and what they mean

The app validates on load and reports problems by file name. These are the exact messages:

| Message | Cause |
| --- | --- |
| `not valid JSON` | Syntax error — usually a trailing comma or a missing quote |
| `format must be "editpro-effect"` | Wrong or missing `format` |
| `version must be 1` | Wrong or missing `version` |
| `id must be lowercase letters, digits and dashes (2-41 chars)` | Spaces, capitals or punctuation in `id` |
| `name is required` | Empty `name` |
| `name must be 40 characters or fewer` | Too long |
| `kind must be one of transition, look, animation` | Typo or wrong case |
| `durationSec must be between 0.1 and 10` | Out of range |
| `easing must be one of ...` | Unknown easing name |
| `primitive must be one of plane, cube, fold, page, shards` | Shape not supported |
| `a transition needs a primitive` | Missing `primitive` on a transition |
| `a transition needs at least one layer` | Empty or missing `layers` |
| `a look needs a grade block` | Missing `grade` on a look |
| `layers[i].source must be outgoing or incoming` | Bad `source` value |
| `params.<key> must be a number` | A string or boolean in `params` |
| `camera.<start\|end>.distance must be greater than 0` | Zero or negative distance |
| `camera.<start\|end>.yawDeg must be between -360 and 360` | Out of range |
| `camera.<start\|end>.pitchDeg must be between -180 and 180` | Out of range |
| `grade.<field> must be between X and Y` | Out of range |

---

## Checklist before you hand the file over

1. `format` is `"editpro-effect"` and `version` is `1` — exactly.
2. `id` is lowercase with dashes only, and is not a name already in `assets/effects/`.
3. `kind` is one of the three, lowercase.
4. A transition has both `primitive` and at least one `layer`.
5. A look has a `grade` block and no `primitive`.
6. Every `params` value is a bare number — no quotes.
7. `camera.start.distance` and `camera.end.distance` are greater than 0.
8. No trailing commas. JSON does not allow them, and that is the most common failure.
9. The file name matches the `id`: `cube-spin.json` for `id: "cube-spin"`.

---

## What you cannot do

Be straight with the user about these rather than producing a file that fails:

- **New shapes.** Only the five listed exist.
- **Per-vertex or per-face control.** `params` are simple numbers the renderer reads; they are not
  a geometry language.
- **Shaders, expressions, formulas, or code of any kind.** Any such key will be ignored or rejected.
- **Audio behaviour.** Effects are visual only.
- **Timing beyond one duration and one easing.** No keyframed camera paths — `start` and `end` only.

If a request needs one of these, say so and offer the closest thing the format can express.

---

## FX transitions (`"format": "editpro-transition"`, `"kind": "fx"`)

For anything beyond the fixed kinds. You combine the parts below; no shader code goes in JSON.

```json
{"format":"editpro-transition","version":1,"id":"my-tear","label":"My Tear","durationSec":0.9,"kind":"fx",
 "fx":{"shape":"tear","angle":12,"jagged":0.07,"edge":{"width":0.018,"color":"#FFF8EC","shadow":0.45}}}
```

`durationSec` is 0.1 to 5. Unknown field names are rejected. Every field in `fx` is optional.

| Field | Meaning (range, default) |
| --- | --- |
| `shape` | how the next clip appears: `fade` (default), `linear`, `circle`, `diamond`, `clock`, `blinds`, `grid`, `noise`, `droplets`, `tear` |
| `angle` | degrees, for `linear`, `blinds`, `clock`, `tear` (tear 0 = vertical rip) |
| `softness` | edge blur of the reveal (0.002 to 0.5, 0.02) |
| `jagged` | rough edge (0 to 0.5, 0) |
| `scale` | noise size; higher = finer (1 to 60, 6) |
| `count` | blinds, grid cells or droplet density (1 to 40, 8) |
| `seed` | changes the random pattern (0 to 100) |
| `split` | how far torn halves travel (1.1 to 3, 1.3) |
| `invert` | `true` reverses the reveal order (not `droplets`/`tear`) |
| `edge` | `width` (0 to 0.2), `color` `#RRGGBB`, `shadow` (0 to 1, tear only) |
| `distort` | `type`: `ripple`, `wave`, `swirl`, `pixelate`, `glitch`, `bulge`; `amount` 0 to 1 (also droplet lens strength) |
| `out` | where the old clip ends up: `x`, `y` (-2 to 2 screens), `scale` (0.05 to 8), `rotate` (degrees) |
| `in` | where the new clip starts from; same fields |
| `blur`, `whip`, `rgb`, `flash` | 0 to 1, strongest mid-transition |
| `curve` | timing `[x1,y1,x2,y2]`; `[0.05,0.85,0.2,1]` = hits hard then slows |

## Preset key curves

A preset key may carry `"curve":[x1,y1,x2,y2]`, the timing from that key to the next.
Without it the clip's normal ease applies.
