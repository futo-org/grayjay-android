uniform highp sampler2D uFrame;
uniform vec2 uInputSize;
uniform vec2 uOutputSize;
out vec4 outColor;

vec4 FsrEasuRF(vec2 p) { return textureGather(uFrame, p, 0); }
vec4 FsrEasuGF(vec2 p) { return textureGather(uFrame, p, 1); }
vec4 FsrEasuBF(vec2 p) { return textureGather(uFrame, p, 2); }

void main() {
    uvec4 con0, con1, con2, con3;
    FsrEasuCon(con0, con1, con2, con3, uInputSize.x, uInputSize.y,
               uInputSize.x, uInputSize.y, uOutputSize.x, uOutputSize.y);
    vec3 color;
    FsrEasuF(color, uvec2(gl_FragCoord.xy), con0, con1, con2, con3);
    outColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
