uniform highp sampler2D uFrame;
uniform vec2 uInputSize;
out vec4 outColor;

vec4 FsrRcasLoadF(ivec2 p) {
    return texelFetch(uFrame, clamp(p, ivec2(0), ivec2(uInputSize) - ivec2(1)), 0);
}

void FsrRcasInputF(inout float r, inout float g, inout float b) {}

void main() {
    uvec4 con;
    FsrRcasCon(con, 0.2);
    vec3 color;
    FsrRcasF(color.r, color.g, color.b, uvec2(gl_FragCoord.xy), con);
    outColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
