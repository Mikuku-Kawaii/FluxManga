/*
 * Copyright 2025 Kyant
 * Licensed under the Apache License, Version 2.0.
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * FluxManga adaptation, 2026-12-19. Rounded capsule and circle-map optics
 * from AndroidLiquidGlass, with normalized spectral sampling and two shadows.
 * See assets/licenses/liquid-material-NOTICE.txt.
 */
package com.flux.manga.ui.glass

internal const val LiquidDropletShader = """
uniform shader content;
uniform float2 resolution;
uniform float4 capsule;
uniform float cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersionAmount;
uniform float lensMagnification;
uniform float highlightStrength;
uniform float innerShadowRadius;
uniform float shadowOffsetY;
uniform float shadowRadius;
uniform float rimWidth;
layout(color) uniform half4 surfaceTint;
layout(color) uniform half4 rimBright;
layout(color) uniform half4 innerShadowColor;
layout(color) uniform half4 dropShadowColor;

float capsuleDistance(float2 p) {
    float2 halfSize = (capsule.zw - capsule.xy) * 0.5;
    float radius = min(cornerRadius, min(halfSize.x, halfSize.y));
    float2 q = abs(p - (capsule.xy + capsule.zw) * 0.5) - halfSize + float2(radius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}
float circleMap(float x) {
    return 1.0 - sqrt(max(1.0 - x * x, 0.0));
}
half4 over(half4 color, half4 base) {
    return half4(color.rgb * color.a, color.a) + base * (1.0 - color.a);
}
half4 main(float2 coord) {
    float sd = capsuleDistance(coord);
    float coverage = 1.0 - smoothstep(-0.5, 0.5, sd);
    float shadowDist = max(capsuleDistance(coord - float2(0.0, shadowOffsetY)), 0.0);
    float shadowFactor = exp(-shadowDist * 2.3 / max(shadowRadius, 1.0));
    shadowFactor *= 1.0 - smoothstep(shadowRadius * 1.25, shadowRadius * 1.85, shadowDist);
    half shadowAlpha = dropShadowColor.a * half(shadowFactor * (1.0 - coverage));
    half4 dropShadow = half4(dropShadowColor.rgb * shadowAlpha, shadowAlpha);
    if (coverage <= 0.0) return dropShadow;

    float2 dx = float2(0.5, 0.0);
    float2 dy = float2(0.0, 0.5);
    float2 gradient = float2(capsuleDistance(coord + dx) - capsuleDistance(coord - dx),
                             capsuleDistance(coord + dy) - capsuleDistance(coord - dy));
    float2 normal = gradient / max(length(gradient), 0.0001);
    float edge = clamp(1.0 + min(sd, 0.0) / max(refractionHeight, 0.001), 0.0, 1.0);
    float bend = circleMap(edge);
    float2 center = (capsule.xy + capsule.zw) * 0.5;
    float2 zoomed = center + (coord - center) / (1.0 + lensMagnification * (1.0 - edge * 0.5));
    float2 baseLookup = zoomed - normal * bend * refractionAmount;
    float2 lo = float2(0.5);
    float2 hi = resolution - lo;
    half4 base;
    if (dispersionAmount > 0.01 && edge > 0.02) {
        float2 disp = normal * bend * dispersionAmount;
        half4 s0 = content.eval(clamp(baseLookup - disp, lo, hi));
        half4 s1 = content.eval(clamp(baseLookup - disp * 0.5, lo, hi));
        half4 s2 = content.eval(clamp(baseLookup, lo, hi));
        half4 s3 = content.eval(clamp(baseLookup + disp * 0.5, lo, hi));
        half4 s4 = content.eval(clamp(baseLookup + disp, lo, hi));
        half3 rgb = s0.rgb * half3(0.50, 0.00, 0.00);
        rgb += s1.rgb * half3(0.40, 0.30, 0.00);
        rgb += s2.rgb * half3(0.10, 0.45, 0.10);
        rgb += s3.rgb * half3(0.00, 0.25, 0.40);
        rgb += s4.rgb * half3(0.00, 0.00, 0.50);
        half alpha = (s0.a + s1.a + s2.a + s3.a + s4.a) * half(0.20);
        base = half4(rgb, alpha);
    } else {
        base = content.eval(clamp(baseLookup, lo, hi));
    }

    base = over(surfaceTint, base);
    float innerDist = max(-sd, 0.0);
    float innerBand = 1.0 - smoothstep(0.0, max(innerShadowRadius, 1.0), innerDist);
    float innerBias = 0.55 + 0.45 * clamp(normal.y, 0.0, 1.0);
    base = over(half4(innerShadowColor.rgb,
        innerShadowColor.a * half(innerBand * innerBand * innerBias)), base);

    float keyLight = pow(max(dot(normal, normalize(float2(-0.7071, -0.7071))), 0.0), 2.0);
    float bounceLight = pow(max(dot(normal, normalize(float2(0.7071, 0.7071))), 0.0), 2.0);
    float rimBand = 1.0 - smoothstep(0.0, rimWidth, innerDist);
    float rimAlpha = (0.18 + 0.68 * keyLight + 0.34 * bounceLight) * rimBand * highlightStrength;
    base = over(half4(rimBright.rgb, rimBright.a * half(min(rimAlpha, 1.0))), base);
    return base * half(coverage) + dropShadow;
}
"""
