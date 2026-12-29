package com.example.wallpaper

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates real, ready-to-import `.iwall` v2 packages demonstrating the full creative freedom
 * of the open animation engine: multi-layer scene graphs, custom state cycling, expressions,
 * keyframes, wave/orbit/spring animations, particles, procedural effects, SVG vector paths,
 * analog/digital clocks, live tokens, wipeable fog, touch bursts, ripples, and GPU AGSL shaders.
 */
object IwallShowcaseGenerator {

    fun buildAuroraLabManifest(): IwallManifest {
        val variables = listOf(
            IwallVariableSpec(
                id = "mood",
                label = "Scene Mood",
                type = IwallVarType.STRING,
                defaultString = "aurora",
                options = listOf("aurora", "sunset", "storm", "sakura"),
            ),
            IwallVariableSpec(
                id = "showStars",
                label = "Stars & Meteors",
                type = IwallVarType.BOOL,
                defaultBool = true,
            ),
            IwallVariableSpec(
                id = "showMist",
                label = "Wipeable Mist",
                type = IwallVarType.BOOL,
                defaultBool = false,
            ),
            IwallVariableSpec(
                id = "analogClock",
                label = "Analog Clock",
                type = IwallVarType.BOOL,
                defaultBool = false,
            ),
            IwallVariableSpec(
                id = "animSpeed",
                label = "Aurora Speed",
                type = IwallVarType.NUMBER,
                defaultNumber = 1.0f,
                min = 0.2f,
                max = 2.5f,
                step = 0.1f,
            ),
            IwallVariableSpec(
                id = "taps",
                label = "Tap Counter",
                type = IwallVarType.NUMBER,
                defaultNumber = 0f,
                min = 0f,
                max = 999f,
                showInControls = false,
            ),
        )

        val sceneLayers = listOf(
            // 1. Dynamic mood-reactive sky gradients
            IwallLayerSpec(
                id = "sky_aurora",
                type = "gradient",
                zIndex = 0,
                whenExpr = "var.mood == 'aurora'",
                fadeDuration = 0.6f,
                gradient = IwallGradientSpec(
                    type = "linear",
                    angle = 90f,
                    stops = listOf(
                        IwallGradientStop(0f, "#04081A"),
                        IwallGradientStop(0.48f, "#0B1E44"),
                        IwallGradientStop(1f, "#0E3B4E"),
                    ),
                ),
            ),
            IwallLayerSpec(
                id = "sky_sunset",
                type = "gradient",
                zIndex = 0,
                whenExpr = "var.mood == 'sunset'",
                fadeDuration = 0.6f,
                gradient = IwallGradientSpec(
                    type = "linear",
                    angle = 90f,
                    stops = listOf(
                        IwallGradientStop(0f, "#1E123A"),
                        IwallGradientStop(0.45f, "#7A2E62"),
                        IwallGradientStop(0.78f, "#E26D4A"),
                        IwallGradientStop(1f, "#F4B364"),
                    ),
                ),
            ),
            IwallLayerSpec(
                id = "sky_storm",
                type = "gradient",
                zIndex = 0,
                whenExpr = "var.mood == 'storm'",
                fadeDuration = 0.6f,
                gradient = IwallGradientSpec(
                    type = "linear",
                    angle = 90f,
                    stops = listOf(
                        IwallGradientStop(0f, "#070B14"),
                        IwallGradientStop(0.55f, "#132036"),
                        IwallGradientStop(1f, "#1B2E45"),
                    ),
                ),
            ),
            IwallLayerSpec(
                id = "sky_sakura",
                type = "gradient",
                zIndex = 0,
                whenExpr = "var.mood == 'sakura'",
                fadeDuration = 0.6f,
                gradient = IwallGradientSpec(
                    type = "linear",
                    angle = 90f,
                    stops = listOf(
                        IwallGradientStop(0f, "#1F1435"),
                        IwallGradientStop(0.46f, "#5C2F66"),
                        IwallGradientStop(0.84f, "#C96A98"),
                        IwallGradientStop(1f, "#F6BDD2"),
                    ),
                ),
            ),

            // 2. Twinkling starfield + shooting stars
            IwallLayerSpec(
                id = "stars_layer",
                type = "effect",
                zIndex = 2,
                height = 0.68f,
                y = 0.34f,
                whenExpr = "var.showStars && var.mood != 'sunset'",
                effect = IwallEffectSpec(
                    type = "starfield",
                    colors = listOf("#FFFFFF", "#B8E8FF", "#FFE8B8"),
                    intensity = 0.90f,
                    speed = 1.0f,
                    count = 85,
                ),
            ),

            // 3. Shimmering Aurora Ribbons (driven by mood & expression!)
            IwallLayerSpec(
                id = "aurora_ribbons",
                type = "effect",
                zIndex = 4,
                height = 0.62f,
                y = 0.32f,
                blendMode = "screen",
                whenExpr = "var.mood == 'aurora'",
                fadeDuration = 0.7f,
                effect = IwallEffectSpec(
                    type = "aurora",
                    colors = listOf("#2CF5B6", "#38C8FF", "#A26BFF", "#47FFA6"),
                    intensity = 0.95f,
                    speed = 1.0f,
                    count = 4,
                    amplitude = 0.055f,
                ),
            ),

            // 4. God rays for golden sunset
            IwallLayerSpec(
                id = "sunset_rays",
                type = "effect",
                zIndex = 4,
                blendMode = "add",
                whenExpr = "var.mood == 'sunset' || var.mood == 'sakura'",
                fadeDuration = 0.7f,
                effect = IwallEffectSpec(
                    type = "god_rays",
                    colors = listOf("#FFD58A"),
                    intensity = 0.95f,
                    speed = 0.7f,
                    count = 7,
                ),
            ),

            // 5. Orbiting glowing Moon / Sun with spring parallax!
            IwallLayerSpec(
                id = "celestial_orb_group",
                type = "group",
                zIndex = 5,
                x = 0.5f,
                y = 0.24f,
                width = 0.30f,
                height = 0.14f,
                parallaxX = -0.65f,
                parallaxY = -0.45f,
                animations = listOf(
                    IwallAnimationSpec(
                        id = "orb_orbit_x",
                        type = "orbit",
                        property = "x",
                        cx = 0.50f, cy = 0.22f, rx = 0.22f, ry = 0.04f, speed = 0.18f,
                    ),
                    IwallAnimationSpec(
                        id = "orb_orbit_y",
                        type = "orbit",
                        property = "y",
                        cx = 0.50f, cy = 0.22f, rx = 0.22f, ry = 0.04f, speed = 0.18f,
                    ),
                ),
                children = listOf(
                    IwallLayerSpec(
                        id = "orb_halo",
                        type = "effect",
                        zIndex = 0,
                        width = 2.6f,
                        height = 2.6f,
                        blendMode = "add",
                        effect = IwallEffectSpec(
                            type = "radial_glow",
                            colors = listOf("#A6E4FF", "#4DA6FF"),
                            intensity = 0.75f,
                            radius = 0.52f,
                        ),
                    ),
                    IwallLayerSpec(
                        id = "orb_disc",
                        type = "shape",
                        zIndex = 1,
                        width = 0.42f,
                        height = 0.42f,
                        shape = IwallShapeSpec(
                            kind = "circle",
                            gradient = IwallGradientSpec(
                                type = "radial",
                                cx = 0.36f,
                                cy = 0.34f,
                                radius = 0.85f,
                                stops = listOf(
                                    IwallGradientStop(0f, "#FFFFFF"),
                                    IwallGradientStop(0.65f, "#DDEEFF"),
                                    IwallGradientStop(1f, "#88B4EE"),
                                ),
                            ),
                        ),
                    ),
                ),
            ),

            // 6. Storm lightning + clouds
            IwallLayerSpec(
                id = "storm_clouds",
                type = "effect",
                zIndex = 6,
                height = 0.55f,
                y = 0.25f,
                whenExpr = "var.mood == 'storm'",
                effect = IwallEffectSpec(
                    type = "clouds",
                    colors = listOf("#4A6382"),
                    intensity = 0.90f,
                    speed = 1.2f,
                    count = 7,
                    radius = 0.85f,
                ),
            ),
            IwallLayerSpec(
                id = "storm_lightning",
                type = "effect",
                zIndex = 7,
                whenExpr = "var.mood == 'storm'",
                blendMode = "add",
                effect = IwallEffectSpec(
                    type = "lightning",
                    colors = listOf("#A8E2FF"),
                    intensity = 1.0f,
                    speed = 1.15f,
                ),
            ),

            // 7. Depth Clock (digital OR analog controlled by variable!)
            IwallLayerSpec(
                id = "clock_digital",
                type = "clock",
                zIndex = 8,
                x = 0.5f,
                y = 0.31f,
                width = 0.88f,
                height = 0.26f,
                parallaxX = -0.35f,
                parallaxY = -0.25f,
                scrollFactor = 1.15f,
                whenExpr = "!var.analogClock",
                fadeDuration = 0.3f,
                text = IwallTextSpec(
                    color = "#FFFFFF",
                    colorBottom = "#A6F4E8",
                    sizeFraction = 0.26f,
                ),
                animations = listOf(
                    IwallAnimationSpec(
                        id = "clock_breathe",
                        type = "wave",
                        property = "y",
                        wave = "sin",
                        center = 0f,
                        amplitude = 0.005f,
                        frequency = 0.25f,
                    ),
                ),
            ),
            IwallLayerSpec(
                id = "clock_analog",
                type = "clock",
                zIndex = 8,
                x = 0.5f,
                y = 0.31f,
                width = 0.54f,
                height = 0.25f,
                parallaxX = -0.35f,
                parallaxY = -0.25f,
                scrollFactor = 1.15f,
                whenExpr = "var.analogClock",
                fadeDuration = 0.3f,
                text = IwallTextSpec(
                    color = "#FFFFFF",
                    colorBottom = "#38F2C2",
                    clockStyle = "analog",
                    showSeconds = true,
                ),
            ),

            // 8. Live Expression Date & Battery Telemetry Line
            IwallLayerSpec(
                id = "date_battery_text",
                type = "text",
                zIndex = 9,
                x = 0.5f,
                y = 0.205f,
                width = 0.84f,
                height = 0.06f,
                parallaxX = -0.35f,
                parallaxY = -0.25f,
                scrollFactor = 1.15f,
                text = IwallTextSpec(
                    text = "{dayShort} · {monthShort} · {battery} · {var.mood}",
                    sizeFraction = 0.036f,
                    color = "#DDF8FF",
                    bold = true,
                    uppercase = true,
                    letterSpacing = 0.16f,
                    shadowRadiusDp = 4f,
                ),
            ),

            // 9. Animated Mountain Silhouette (SVG path data!)
            IwallLayerSpec(
                id = "mountain_range",
                type = "shape",
                zIndex = 10,
                x = 0.5f,
                y = 0.72f,
                width = 1.24f,
                height = 0.28f,
                parallaxX = -0.82f,
                parallaxY = -0.32f,
                shape = IwallShapeSpec(
                    kind = "path",
                    pathData = "M0,100 L0,62 L18,34 L34,58 L52,18 L72,54 L88,28 L100,48 L100,100 Z",
                    gradient = IwallGradientSpec(
                        type = "linear",
                        angle = 90f,
                        stops = listOf(
                            IwallGradientStop(0f, "#182848"),
                            IwallGradientStop(1f, "#090F22"),
                        ),
                    ),
                ),
            ),

            // 10. Animated Liquid Waves foreground
            IwallLayerSpec(
                id = "ocean_waves",
                type = "effect",
                zIndex = 12,
                x = 0.5f,
                y = 0.65f,
                width = 1.2f,
                height = 0.80f,
                parallaxX = -1.05f,
                parallaxY = -0.4f,
                effect = IwallEffectSpec(
                    type = "waves",
                    colors = listOf("#164B68", "#10324E", "#0A1E36"),
                    intensity = 1.0f,
                    speed = 0.85f,
                    count = 3,
                    frequency = 1.4f,
                    amplitude = 0.025f,
                ),
            ),

            // 11. Mood-specific Particle Systems
            IwallLayerSpec(
                id = "particles_fireflies",
                type = "particles",
                zIndex = 14,
                whenExpr = "var.mood == 'aurora' || var.mood == 'sunset'",
                particles = IwallParticleSpec(
                    preset = "fireflies",
                    count = 34,
                    region = IwallNormRect(0.05f, 0.35f, 0.90f, 0.58f),
                    touchMode = "attract",
                ),
            ),
            IwallLayerSpec(
                id = "particles_rain",
                type = "particles",
                zIndex = 14,
                whenExpr = "var.mood == 'storm'",
                particles = IwallParticleSpec(
                    preset = "rain",
                    count = 110,
                    region = IwallNormRect(0f, 0f, 1f, 1f),
                    reactToGyro = true,
                ),
            ),
            IwallLayerSpec(
                id = "particles_petals",
                type = "particles",
                zIndex = 14,
                whenExpr = "var.mood == 'sakura'",
                particles = IwallParticleSpec(
                    preset = "petals",
                    count = 42,
                    region = IwallNormRect(0f, 0f, 1f, 1f),
                    touchMode = "repel",
                    reactToGyro = true,
                ),
            ),

            // 12. Interactive Ripples layer (expands on every tap!)
            IwallLayerSpec(
                id = "touch_ripples",
                type = "effect",
                zIndex = 15,
                blendMode = "add",
                effect = IwallEffectSpec(
                    type = "ripples",
                    colors = listOf("#7CFFDB", "#9CEBFF", "#FFD676"),
                    intensity = 0.95f,
                    speed = 1.1f,
                    radius = 0.55f,
                ),
            ),

            // 13. Swinging Spring-Physics Lantern Crest
            IwallLayerSpec(
                id = "swing_badge",
                type = "shape",
                zIndex = 16,
                x = 0.84f,
                y = 0.44f,
                width = 0.09f,
                height = 0.045f,
                parallaxX = -1.2f,
                parallaxY = -0.6f,
                shape = IwallShapeSpec(
                    kind = "star",
                    points = 6,
                    innerRatio = 0.46f,
                    fillColor = "#FFD972",
                    strokeColor = "#FFFFFF",
                    strokeWidthDp = 1.4f,
                ),
                animations = listOf(
                    IwallAnimationSpec(
                        id = "badge_spin",
                        type = "spin",
                        property = "rotation",
                        speed = 24f,
                    ),
                    IwallAnimationSpec(
                        id = "badge_spring",
                        type = "spring",
                        property = "x",
                        source = "parallaxX",
                        amplitude = 0.06f,
                        stiffness = 18f,
                        damping = 0.78f,
                    ),
                ),
            ),

            // 14. Optional Wipeable Mist overlay
            IwallLayerSpec(
                id = "mist_overlay",
                type = "effect",
                zIndex = 18,
                whenExpr = "var.showMist",
                fadeDuration = 0.5f,
                effect = IwallEffectSpec(
                    type = "wipeable_fog",
                    colors = listOf("#CFE4F5"),
                    intensity = 0.85f,
                    refogSeconds = 16f,
                    reactToTouch = true,
                ),
            ),

            // 15. Subtle status badge driven by live tap counter
            IwallLayerSpec(
                id = "tap_hint_text",
                type = "text",
                zIndex = 19,
                x = 0.5f,
                y = 0.90f,
                width = 0.90f,
                height = 0.04f,
                opacity = 0.65f,
                text = IwallTextSpec(
                    text = "Tap = Ripple · Double-Tap = Mood · Taps: {var.taps}",
                    sizeFraction = 0.026f,
                    color = "#E8F6FF",
                    letterSpacing = 0.08f,
                ),
            ),
        )

        val interactions = listOf(
            // Any tap creates ripple + particle burst + increments counter!
            IwallInteractionRule(
                id = "tap_burst",
                trigger = "tap",
                actions = listOf(
                    IwallActionSpec(type = "spawn_ripple", color = "#7CFFDB"),
                    IwallActionSpec(type = "spawn_burst", color = "#FFE694", count = 20),
                    IwallActionSpec(type = "increment_var", target = "taps", amount = 1f, min = 0f, max = 999f),
                    IwallActionSpec(type = "haptic", haptic = "light"),
                ),
            ),
            // Double-tap anywhere OR shake cycles mood!
            IwallInteractionRule(
                id = "double_tap_mood",
                trigger = "double_tap",
                actions = listOf(
                    IwallActionSpec(type = "cycle_var", target = "mood"),
                    IwallActionSpec(type = "spawn_burst", color = "#9CEBFF", count = 30),
                    IwallActionSpec(type = "haptic", haptic = "medium"),
                ),
            ),
            IwallInteractionRule(
                id = "shake_mood",
                trigger = "shake",
                actions = listOf(
                    IwallActionSpec(type = "cycle_var", target = "mood"),
                    IwallActionSpec(type = "spawn_ripple", color = "#FFD676"),
                    IwallActionSpec(type = "haptic", haptic = "medium"),
                ),
            ),
            // Swipe left/right cycles mood too
            IwallInteractionRule(
                id = "swipe_left_mood",
                trigger = "swipe_left",
                actions = listOf(
                    IwallActionSpec(type = "cycle_var", target = "mood"),
                ),
            ),
            // Tap the spinning star badge to toggle analog vs digital clock!
            IwallInteractionRule(
                id = "tap_star_clock",
                trigger = "tap",
                layerId = "swing_badge",
                actions = listOf(
                    IwallActionSpec(type = "toggle_var", target = "analogClock"),
                    IwallActionSpec(type = "spawn_burst", color = "#FFFFFF", count = 24),
                ),
            ),
        )

        return IwallManifest(
            format = IwallManifest.FORMAT_ID,
            formatVersion = 2,
            id = "aurora_lab_v2",
            name = "Aurora Lab v2",
            author = "Interactive Wallpapers",
            description = "Zero-image v2 demo: aurora, starfield, SVG peaks, waves, rain/petals/fireflies, spring physics, analog/digital clock & live mood cycling.",
            backdropColor = "#04081A",
            variables = variables,
            sceneLayers = sceneLayers,
            interactions = interactions,
            defaults = IwallDefaults(lampOn = true, clockStyle = "classic", flickerIntensity = 0.25f),
            useUnlockZoom = true,
            useGyroParallax = true,
        )
    }

    fun writeAuroraLabZip(zip: ZipOutputStream) {
        val manifest = buildAuroraLabManifest()
        zip.putNextEntry(ZipEntry(IwallManifest.MANIFEST_FILENAME))
        zip.write(manifest.toPrettyJson().toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.putNextEntry(ZipEntry("shaders/example_plasma.agsl"))
        zip.write(SAMPLE_AGSL_SHADER.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.putNextEntry(ZipEntry("IWALL_FORMAT_GUIDE.md"))
        zip.write(IwallDocumentation.MARKDOWN_GUIDE.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    val SAMPLE_AGSL_SHADER: String = """
        uniform float2 iResolution;
        uniform float iTime;
        uniform float2 iParallax;
        uniform float2 iTouch;
        uniform float iTouchActive;
        uniform half4 iColor0;
        uniform half4 iColor1;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / iResolution;
            float2 p = uv - 0.5 + iParallax * 0.08;
            float wave = sin(p.x * 8.0 + iTime * 1.4) * 0.15 + cos(p.y * 6.0 - iTime * 0.9) * 0.12;
            float glow = smoothstep(0.55, 0.0, length(uv - iTouch)) * iTouchActive;
            float m = clamp(0.5 + wave + glow * 0.4, 0.0, 1.0);
            return mix(half4(0.03, 0.07, 0.22, 1.0), half4(0.16, 0.85, 0.72, 1.0), m);
        }
    """.trimIndent()
}
