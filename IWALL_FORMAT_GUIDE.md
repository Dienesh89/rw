# `.iwall` Open Animation & Scene Engine Guide (v2.0)

`.iwall` is the open, declarative package format for **Interactive Wallpapers**.
Version 2 gives creators full freedom to build animated scenes while keeping **100% backwards compatibility** with v1 (`bg.png` / `fg_on.png` / `fg_off.png`) packs.

## Archive Structure & Limits
A `.iwall` file is simply a standard **ZIP archive** renamed to `.iwall`. Nested subdirectories are supported:

```text
my_wallpaper.iwall
├── manifest.json          # Required (v1 or v2)
├── images/                # PNG, JPG, WebP, animated GIF/WebP
├── frames/                # Frame sequences & sprite sheets
├── fonts/                 # Custom .ttf / .otf fonts
├── audio/                 # Interactive .wav / .mp3 / .ogg SFX
└── shaders/               # GPU AGSL .agsl fragment shaders (API 33+)
```

- **Safety Rule (Play Policy):** Strictly data-only. Executable files (`.dex`, `.jar`, `.so`, `.apk`, `.sh`, `.exe`, `.bat`, `.cmd`, `.js`), path traversal (`..`), and dotfiles are rejected on import.
- **Limits:** Max **256 files**, **40 MB per file**, **150 MB unpacked**.

---

## 1. Scene Layers (12 Types)
Define any ordered list of layers inside `"sceneLayers"` (with recursive `"children"` inside `"group"`):

| Type | Capabilities |
|---|---|
| `image` | Static PNG/JPG/WebP with `fit` (`cover`, `contain`, `fill`, `fitWidth`, `fitHeight`) |
| `animated_image` | Hardware-accelerated animated GIF / WebP (`ImageDecoder`, API 28+) |
| `spritesheet` | Grid sprite sheet (`cols`, `rows`, `frameCount`, `fps`, `loop`, `pingPong`) |
| `frame_sequence` | Ordered frames array (`frames: [...]`, `fps`, `loop`, `pingPong`) |
| `gradient` | `linear`, `radial`, or `sweep` multi-stop gradient |
| `shape` | `rect`, `round_rect`, `circle`, `ellipse`, `ring`, `arc`, `line`, `star`, `polygon`, or SVG `path` (`pathData`) |
| `text` | Live token text (`{time}`, `{dayShort}`, `{monthShort}`, `{battery}`, `{temp}`, `{city}`, `{var.mood}`) with custom `.ttf`/`.otf` fonts |
| `clock` | Built-in `classic`, `stacked`, `minimal`, or live `analog` clock with seconds hand |
| `particles` | 19 presets (`rain`, `snow`, `dust`, `fireflies`, `sparks`, `embers`, `petals`, `leaves`, `bubbles`, `stars`, `confetti`, `smoke`, `ash`, `hearts`, `matrix`, `drips`, `sakura`, `fireworks`, `custom`), up to 400 particles, gyro wind & touch `repel`/`attract` |
| `effect` | 17 procedural effects (`radial_glow`/`bloom`, `light_cone`, `god_rays`, `aurora`, `clouds`/`fog`, `lightning`, `ripples`, `waves`, `lens_flare`, `vignette`, `film_grain`, `scanlines`, `wipeable_fog`, `color_wash`, `starfield`, `fire`/`candle`, `matrix`) |
| `agsl_shader` | Custom Android 13+ GPU `RuntimeShader` (`file` or inline `code`) with automatic gradient fallback on API < 33 |
| `group` | Transform container with nested `children` |

**Common layer props:** `id`, `type`, `zIndex`, `x`, `y`, `width`, `height`, `anchorX`, `anchorY`, `scaleX`, `scaleY`, `rotation`, `opacity`, `blendMode` (`normal`, `add`, `screen`, `multiply`, `overlay`, `lighten`, `darken`, `xor`), `parallaxX`, `parallaxY`, `scrollFactor`, `when`, `fadeDuration`, `hitBox`.

---

## 2. Animations & Easing (8 Types)
Attach any array of `animations` to any layer property (`x`, `y`, `width`, `height`, `scaleX`, `scaleY`, `rotation`, `opacity`):

- `keyframes` — multi-stop keyframe timeline (`t`, `v`, `easing`)
- `wave` / `oscillate` — `sin`, `cos`, `tri`, `saw`, `square`
- `spin` / `scroll` — continuous linear motion
- `flicker` — organic candle/neon jitter
- `orbit` — elliptical orbit (`cx`, `cy`, `rx`, `ry`, `speed`, `phase`)
- `parallax_bind` / `bind` — bind directly to sensor or runtime variable
- `spring` — damped spring physics (`source`, `amplitude`, `stiffness`, `damping`)
- `expression` / `expr` — sandboxed pure-Kotlin math expression

**Easings:** `linear`, `easeIn`, `easeOut`, `easeInOut`, `easeInQuad/Out/InOut`, `easeInCubic/Out/InOut`, `easeInQuint/Out/InOut`, `easeInSine/Out/InOut`, `easeOutBack`, `easeOutElastic`, `easeOutBounce`, `step`.

---

## 3. Expressions, Telemetry & Persistent Variables
- **Variables (`manifest.variables`):** Declare `bool`, `number`, `string`, or `color`. Setting `"showInControls": true` exposes them automatically as live Switches, Sliders, and Chips in Wallpaper Studio!
- **Built-in inputs:** `time`, `dt`, `w`, `h`, `parallaxX`, `parallaxY`, `shake`, `scroll`, `unlockZoom`, `touchX`, `touchY`, `touchDown`, `battery`, `charging`, `hour`, `minute`, `second`, `dayFrac`, `isNight`, `isDawn`, `isDusk`, `isDay`, `isRaining`, `isSnowing`, `isThunderstorm`, `isFoggy`, `isCloudy`, `tempC`, `lampOn`, `lampIntensity`, `fps`, `var.<id>`.
- **Functions:** `sin`, `cos`, `tan`, `asin`, `acos`, `atan`, `atan2`, `abs`, `floor`, `ceil`, `round`, `sqrt`, `pow`, `exp`, `log`, `ln`, `sign`, `rad`, `deg`, `fract`, `min`, `max`, `mod`, `clamp`, `lerp`, `mix`, `step`, `smoothstep`, `noise`, `noise2`.
- **Conditional Layers:** `"when": "var.mood == 'storm' && isNight"` with smooth `"fadeDuration": 0.6`.

---

## 4. GPU AGSL Shader Uniforms (Android 13+)
Auto-injected whenever declared in your shader source:
- `uniform float2 iResolution;`
- `uniform float iTime;`
- `uniform float2 iParallax;`
- `uniform float2 iTouch;`
- `uniform float iTouchActive;`
- `uniform float iShake;`
- `uniform float iBattery;`
- `uniform float iCharging;`
- `uniform float iHour;`
- `uniform float iRain;`
- `uniform float iLamp;`
- `uniform float iScroll;`
- `uniform half4 iColor0..3;`
- Any custom float uniforms in `"uniforms": { "speed": 1.2 }`

---

## 5. Interactive Triggers & Actions
- **Triggers:** `tap`, `double_tap`, `long_press`, `swipe_left`, `swipe_right`, `swipe_up`, `swipe_down`, `shake`, `charging_start`, `charging_end`, `unlock`, `wake`.
- **Actions:** `toggle_var`, `cycle_var`, `set_var`, `increment_var`, `toggle_lamp`, `spawn_ripple`, `spawn_burst`, `play_audio`, `haptic`, `reset_vars`.

---

## 6. Try the Built-in Reference Pack
In **Interactive Wallpapers → Scenes**, tap **Try Aurora Lab v2** to install and inspect a complete zero-image v2 pack, then export and unzip it to see every feature live!

## 7. Package via Terminal / Python
```bash
zip -r my_scene.iwall manifest.json images/ frames/ fonts/ audio/ shaders/
```
