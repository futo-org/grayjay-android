precision highp float;
uniform sampler2D uFrame;
varying vec2 vTexCoord;

void main() {
    gl_FragColor = texture2D(uFrame, vTexCoord);
}
