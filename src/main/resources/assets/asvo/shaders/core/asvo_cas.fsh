#version 330
#extension GL_ARB_separate_shader_objects : require

#ifndef ASVO_CAS_SHARPNESS
#define ASVO_CAS_SHARPNESS 0.65
#endif

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 texel = 1.0 / max(vec2(textureSize(InSampler, 0)), vec2(1.0));
    vec3 e = texture(InSampler, texCoord).rgb;
    vec3 b = texture(InSampler, texCoord + vec2(0.0, -texel.y)).rgb;
    vec3 d = texture(InSampler, texCoord + vec2(-texel.x, 0.0)).rgb;
    vec3 f = texture(InSampler, texCoord + vec2(texel.x, 0.0)).rgb;
    vec3 h = texture(InSampler, texCoord + vec2(0.0, texel.y)).rgb;

    vec3 mn = min(e, min(min(b, d), min(f, h)));
    vec3 mx = max(e, max(max(b, d), max(f, h)));
    vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, 1e-5), 0.0, 1.0));
    float peak = -1.0 / mix(8.0, 5.0, clamp(float(ASVO_CAS_SHARPNESS), 0.0, 1.0));
    vec3 w = amp * peak;
    vec3 color = clamp((e + (b + d + f + h) * w) / (1.0 + 4.0 * w), 0.0, 1.0);
    fragColor = vec4(color, 1.0);
}
