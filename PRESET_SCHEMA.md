# EditPro Importable Preset Schema

Drop any `.json` matching this format into EditPro via **Effects → Import** (or tell any AI agent to generate one following this spec).

## Keyframe Preset (`editpro-preset`)
Applies editable keyframes directly onto the selected clip.

```json
{
  "format": "editpro-preset",
  "version": 1,
  "id": "my-preset",
  "label": "My Preset",
  "anchor": "full",
  "spanSec": 0.6,
  "keys": [
    { "at": 0.0, "scale": 100, "opacity": 0, "x": -8, "y": 0 },
    { "at": 1.0, "scale": 115, "opacity": 100, "x": 0, "y": 0 }
  ]
}
```

### Fields
- `format` (required): `"editpro-preset"`
- `version` (required): `1`
- `id` (required): lowercase letters, digits, dashes (`^[a-z0-9][a-z0-9-]{1,40}$`)
- `label` (required): short display name
- `anchor` (optional): `"full"` (default, stretches across clip), `"head"` (starts at clip head), `"tail"` (ends at clip tail)
- `spanSec` (optional): duration in seconds when `anchor` is `"head"` or `"tail"` (default `0.6`)
- `keys` (required): array of **at least 2** keyframes, each with:
  - `at` (required): normalized position `0.0..1.0`
  - Optional animated numbers (omitted fields preserve the clip's current value):
    `scale` (`%`), `opacity` (`0..100`), `rotation` (deg), `x` (`%`), `y` (`%`),
    `brightness` (`%`, `100` = normal, `0` = black, `220` = bright white),
    `contrast` (`%`), `saturation` (`%`), `temperature` (`-100..100`), `vignette` (`0..100`)
