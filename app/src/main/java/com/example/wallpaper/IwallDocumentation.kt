package com.example.wallpaper

/**
 * Built-in documentation strings for the `.iwall` custom interactive wallpaper file format (v1 & v2).
 * Kept in sync with `/IWALL_FORMAT_GUIDE.md` so users can read, copy, or export the guide
 * directly from inside the app on mobile.
 */
object IwallDocumentation {

    val AI_MANIFEST_PROMPT: String = """
Create a valid v2 `manifest.json` file for an Android `.iwall` Open Animation & Scene Engine live wallpaper pack.

Format Rules:
- "format": "iwall"
- "formatVersion": 2
- "id": lowercase snake_case slug (max 40 chars)
- "name": short display name (max 48 chars)
- "author": creator name
- "description": 1 short sentence describing the scene
- "backdropColor": hex color string (e.g. "#04081A")
- "useUnlockZoom": true | false
- "useGyroParallax": true | false
- Strictly data-only (NO .dex, .jar, .so, .apk, .sh, .js). Nested folders allowed: images/, frames/, fonts/, audio/, shaders/.

Top-level sections:
1. "variables": array of user/state variables:
   - { "id", "label", "type": "bool"|"number"|"string"|"color", "default", "min", "max", "step", "options": [...], "showInControls": true }
   - Exposed in expressions as `var.<id>` and in text tokens as `{var.<id>}`.
2. "fonts": map alias -> "fonts/custom.ttf" (or .otf)
3. "audio": map alias -> "audio/sfx.wav" (or .mp3/.ogg)
4. "sceneLayers": ordered array of arbitrary layers (supports nesting via "children" on type "group"):
   - Common props: "id", "type", "zIndex", "x" (0..1 center), "y" (0..1 center), "width", "height", "anchorX", "anchorY", "scaleX", "scaleY", "rotation", "opacity", "blendMode" ("normal"|"add"|"screen"|"multiply"|"overlay"|"lighten"|"darken"|"xor"), "parallaxX", "parallaxY", "scrollFactor", "when": "<expr>", "fadeDuration": 0.4, "hitBox": {x,y,w,h}
   - Layer types:
     * "image": "src" (nested relative path), "fit" ("cover"|"contain"|"fill"|"fitWidth"|"fitHeight")
     * "animated_image": "src" (animated GIF/WebP via ImageDecoder API 28+)
     * "spritesheet": "src", "sprite": { "cols", "rows", "frameCount", "fps", "loop", "pingPong" }
     * "frame_sequence": "frames": ["frames/01.png", ...], "sprite": { "fps", "loop", "pingPong" }
     * "gradient": "gradient": { "type": "linear"|"radial"|"sweep", "angle", "cx", "cy", "radius", "stops": [{"offset":0,"color":"#..."}] }
     * "shape": "shape": { "kind": "rect"|"round_rect"|"circle"|"ellipse"|"ring"|"arc"|"line"|"star"|"polygon"|"path", "cornerRadius", "points", "innerRatio", "pathData" (SVG M/L/C/Z), "fillColor", "strokeColor", "strokeWidthDp", "gradient" }
     * "text": "text": { "text": "{time} · {battery} · {var.mood}", "font", "sizeFraction", "color", "colorBottom", "bold", "uppercase", "letterSpacing", "shadowRadiusDp", "align" }
     * "clock": "text": { "clockStyle": "classic"|"stacked"|"minimal"|"analog", "color", "colorBottom", "showSeconds", "font" }
     * "particles": "particles": { "preset": "rain"|"snow"|"dust"|"fireflies"|"sparks"|"embers"|"petals"|"leaves"|"bubbles"|"stars"|"confetti"|"smoke"|"ash"|"hearts"|"matrix"|"drips"|"sakura"|"fireworks"|"custom", "count" (<=400), "region": {x,y,w,h}, "reactToGyro", "touchMode": "none"|"repel"|"attract", "image" }
     * "effect": "effect": { "type": "radial_glow"|"bloom"|"light_cone"|"god_rays"|"aurora"|"clouds"|"fog"|"lightning"|"ripples"|"waves"|"lens_flare"|"vignette"|"film_grain"|"scanlines"|"wipeable_fog"|"color_wash"|"starfield"|"fire"|"candle"|"matrix", "colors": ["#..."], "intensity", "speed", "count", "radius", "amplitude", "frequency", "refogSeconds", "reactToTouch" }
     * "agsl_shader": "shader": { "file": "shaders/custom.agsl" or inline "code", "colors": ["#..."], "uniforms": { "speed": 1.2 } }
       (Auto uniforms: iResolution, iTime, iParallax, iTouch, iTouchActive, iShake, iBattery, iCharging, iHour, iRain, iLamp, iScroll, iColor0..3)
     * "group": container with recursive "children": [...]
   - "animations": array attached to any layer:
     * "keyframes": "property", "duration", "loop", "pingPong", "keyframes": [{"t":0,"v":0,"easing":"easeInOutCubic"}]
     * "wave"|"oscillate": "property", "wave": "sin"|"cos"|"tri"|"saw"|"square", "center", "amplitude", "frequency", "phase"
     * "spin"|"scroll": "property", "speed"
     * "flicker": "property", "center", "amplitude"
     * "orbit": "property": "x"|"y", "cx", "cy", "rx", "ry", "speed", "phase"
     * "parallax_bind"|"bind": "property", "source", "multiplier", "offset"
     * "spring": "property", "source", "amplitude", "stiffness", "damping"
     * "expression"|"expr": "property", "expr": "<math expr>"
5. "interactions": array of event rules:
   - { "id", "trigger": "tap"|"double_tap"|"long_press"|"swipe_left"|"swipe_right"|"swipe_up"|"swipe_down"|"shake"|"charging_start"|"charging_end"|"unlock"|"wake", "layerId" (optional), "hitBox" (optional), "actions": [ { "type": "toggle_var"|"cycle_var"|"set_var"|"increment_var"|"toggle_lamp"|"spawn_ripple"|"spawn_burst"|"play_audio"|"haptic"|"reset_vars", "target", "value", "amount", "min", "max", "color", "count", "audio", "haptic": "light"|"medium" } ] }

Expression environment:
time, dt, w, h, parallaxX, parallaxY, shake, scroll, unlockZoom, touchX, touchY, touchDown, battery, charging, hour, minute, second, dayFrac, isNight, isDawn, isDusk, isDay, isRaining, isSnowing, isThunderstorm, isFoggy, isCloudy, tempC, lampOn, lampIntensity, fps, var.<id>.
Functions: sin, cos, tan, asin, acos, atan, atan2, abs, floor, ceil, round, sqrt, pow, exp, log, ln, sign, rad, deg, fract, min, max, mod, clamp, lerp, mix, step, smoothstep, noise, noise2.

Output ONLY valid JSON matching my wallpaper description below:
[Describe your animated scene, colors, layers, particles/effects/shaders, clock, variables, and tap/shake interactions here]
""".trimIndent()

    val STARTER_MANIFEST_JSON: String = IwallShowcaseGenerator.buildAuroraLabManifest().toPrettyJson()

    val SHORT_README: String = """
# .iwall Custom Interactive Wallpaper Package (v2 Open Engine)

This archive is a standard ZIP file renamed with the `.iwall` extension for **Interactive Wallpapers**.

## What You Can Put Inside
- `manifest.json` (required) — full v2 scene graph, animations, expressions, variables, and interactions (v1 legacy manifests also work!)
- `images/` — PNG, JPG, WebP, or animated GIF/WebP assets
- `frames/` — image sequences & sprite sheets
- `fonts/` — custom `.ttf` / `.otf` fonts
- `audio/` — interactive `.wav` / `.mp3` / `.ogg` sound effects
- `shaders/` — GPU AGSL `.agsl` fragment shaders (Android 13+, with automatic gradient fallback)

## Quick Steps
1. Rename `.iwall` → `.zip` and extract.
2. Edit `manifest.json` or drop in your own images, shaders, fonts, and audio.
3. Re-zip the contents (not a wrapper folder containing junk) and rename back to `your_name.iwall`.
4. Open **Interactive Wallpapers → Scenes → Import .iwall**.

See `IWALL_FORMAT_GUIDE.md` for full layer, animation, expression, particle, shader, and AI references.
""".trimIndent()

    val MARKDOWN_GUIDE: String = """
# `.iwall` Open Animation & Scene Engine Guide (v2.0)

`.iwall` is the open, declarative package format for **Interactive Wallpapers**.
Version 2 unlocks complete creative freedom while staying **100% backwards-compatible** with v1 (`bg.png` / `fg_on.png` / `fg_off.png`) packs.

## Archive Structure & Limits
A `.iwall` file is a standard **ZIP archive** renamed to `.iwall`. Nested subdirectories are fully supported:

```text
my_wallpaper.iwall
├── manifest.json          # Required (v1 or v2)
├── images/                # PNG, JPG, WebP, animated GIF/WebP
├── frames/                # Frame sequences & sprite sheets
├── fonts/                 # Custom .ttf / .otf fonts
├── audio/                 # Interactive .wav / .mp3 / .ogg SFX
└── shaders/               # GPU AGSL .agsl shaders (API 33+)
```

- **Safety Rule:** Strictly data-only (Play Policy compliant). Executable files (`.dex`, `.jar`, `.so`, `.apk`, `.sh`, `.exe`, `.bat`, `.cmd`, `.js`) and path traversal (`..`, dotfiles) are blocked on import.
- **Package Limits:** Max **256 files**, **40 MB per file**, **150 MB unpacked**.

---

## 1. Scene Layers (12 Types)
Define any number of ordered layers in `sceneLayers` (nested recursively inside `group.children`):

| Type | Purpose |
|---|---|
| `image` | Static PNG/JPG/WebP with `fit` modes (`cover`, `contain`, `fill`, `fitWidth`, `fitHeight`) |
| `animated_image` | Hardware-accelerated animated GIF / WebP (`ImageDecoder` API 28+) |
| `spritesheet` | Grid sprite sheet (`cols`, `rows`, `frameCount`, `fps`, `loop`, `pingPong`) |
| `frame_sequence` | Ordered array of frame images (`frames: [...]`, `fps`, `loop`, `pingPong`) |
| `gradient` | `linear`, `radial`, or `sweep` multi-stop animated gradient |
| `shape` | `rect`, `round_rect`, `circle`, `ellipse`, `ring`, `arc`, `line`, `star`, `polygon`, or SVG `path` (`pathData`) |
| `text` | Live token text (`{time}`, `{battery}`, `{temp}`, `{city}`, `{var.mood}`) with custom `.ttf`/`.otf` fonts |
| `clock` | Built-in `classic`, `stacked`, `minimal`, or live `analog` clock with seconds hand |
| `particles` | 19 presets (`rain`, `snow`, `dust`, `fireflies`, `sparks`, `embers`, `petals`, `leaves`, `bubbles`, `stars`, `confetti`, `smoke`, `ash`, `hearts`, `matrix`, `drips`, `sakura`, `fireworks`, `custom`), up to 400 particles, gyro tilt & touch `repel`/`attract` |
| `effect` | 17 procedural FX (`radial_glow`/`bloom`, `light_cone`, `god_rays`, `aurora`, `clouds`/`fog`, `lightning`, `ripples`, `waves`, `lens_flare`, `vignette`, `film_grain`, `scanlines`, `wipeable_fog`, `color_wash`, `starfield`, `fire`/`candle`, `matrix`) |
| `agsl_shader` | Custom Android 13+ GPU `RuntimeShader` (inline `code` or `file: "shaders/..."`) with automatic gradient fallback |
| `group` | Transform container holding nested `children` layers |

**Blend modes:** `normal`, `add`, `screen`, `multiply`, `overlay`, `lighten`, `darken`, `xor`.

---

## 2. Animations & Curves (8 Types)
Attach any list of `animations` to any layer property (`x`, `y`, `width`, `height`, `scaleX`, `scaleY`, `rotation`, `opacity`):

- `keyframes` — multi-stop keyframe timeline with easing (`linear`, `easeIn/Out/InOut`, `Quad/Cubic/Quint/Sine/Back/Elastic/Bounce`, `step`)
- `wave` / `oscillate` — `sin`, `cos`, `tri`, `saw`, `square`
- `spin` / `scroll` — continuous linear rate
- `flicker` — organic candle / neon micro-jitter
- `orbit` — elliptical motion around `(cx, cy)` with `(rx, ry)`
- `parallax_bind` / `bind` — bind property directly to sensor/state (`parallaxX`, `battery`, `hour`, etc.)
- `spring` — damped spring physics responding to gyro, touch, or variables
- `expression` / `expr` — sandboxed pure-Kotlin math AST formula

---

## 3. Expressions, Telemetry & Custom Variables
- **Variables (`manifest.variables`):** Declare `bool`, `number`, `string`, or `color` variables. Those with `"showInControls": true` automatically appear as **live Switches, Sliders, and Chips** inside Wallpaper Studio!
- **Telemetry:** `time`, `dt`, `w`, `h`, `parallaxX`, `parallaxY`, `shake`, `scroll`, `unlockZoom`, `touchX`, `touchY`, `touchDown`, `battery`, `charging`, `hour`, `minute`, `second`, `dayFrac`, `isNight`, `isDawn`, `isDusk`, `isDay`, `isRaining`, `isSnowing`, `isThunderstorm`, `isFoggy`, `isCloudy`, `tempC`, `lampOn`, `lampIntensity`, `fps`, `var.<id>`.
- **Functions:** `sin cos tan asin acos atan atan2 abs floor ceil round sqrt pow exp log ln sign rad deg fract min max mod clamp lerp mix step smoothstep noise noise2`.
- **Conditional Rendering:** Add `"when": "var.mood == 'storm' && isNight"` and `"fadeDuration": 0.5` on any layer for smooth crossfades.

---

## 4. GPU AGSL Shader Uniforms
Auto-injected into every `agsl_shader` when declared:
`iResolution` (`float2`), `iTime` (`float`), `iParallax` (`float2`), `iTouch` (`float2`), `iTouchActive` (`float`), `iShake` (`float`), `iBattery` (`float`), `iCharging` (`float`), `iHour` (`float`), `iRain` (`float`), `iLamp` (`float`), `iScroll` (`float`), `iColor0..3` (`half4`), plus any custom floats in `"uniforms": { ... }`.

---

## 5. Interactive Triggers & Actions
- **Triggers:** `tap`, `double_tap`, `long_press`, `swipe_left`, `swipe_right`, `swipe_up`, `swipe_down`, `shake`, `charging_start`, `charging_end`, `unlock`, `wake`.
- **Actions:** `toggle_var`, `cycle_var`, `set_var`, `increment_var`, `toggle_lamp`, `spawn_ripple`, `spawn_burst`, `play_audio`, `haptic`, `reset_vars`.

---

## 6. AI Manifest Prompt
```text
$AI_MANIFEST_PROMPT
```

## 7. Packaging via Terminal / Python
```bash
zip -r my_scene.iwall manifest.json images/ shaders/ fonts/ audio/
```
""".trimIndent()
}
