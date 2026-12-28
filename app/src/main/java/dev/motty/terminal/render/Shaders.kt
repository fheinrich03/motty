package dev.motty.terminal.render

import android.opengl.GLES30

/** GLSL ES 3.00 programs for [TerminalRenderer]. All output is premultiplied alpha. */
internal object Shaders {
    // Location 0: unit quad corner. Instance: rect (x, y, w, h in pixels), color (rgb, alpha).
    const val RECT_VERTEX = """#version 300 es
layout(location = 0) in vec2 a_corner;
layout(location = 1) in vec4 a_rect;
layout(location = 2) in vec4 a_color;
uniform vec2 u_viewport;
out vec4 v_color;
void main() {
    vec2 pixel = a_rect.xy + a_corner * a_rect.zw;
    vec2 ndc = pixel / u_viewport * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    v_color = a_color;
}
"""

    const val RECT_FRAGMENT = """#version 300 es
precision mediump float;
in vec4 v_color;
out vec4 o_color;
void main() {
    o_color = vec4(v_color.rgb * v_color.a, v_color.a);
}
"""

    // Instance: rect, atlas uv (u0, v0, u1, v1), color (rgb, alpha), color-glyph flag.
    const val GLYPH_VERTEX = """#version 300 es
layout(location = 0) in vec2 a_corner;
layout(location = 1) in vec4 a_rect;
layout(location = 2) in vec4 a_uv;
layout(location = 3) in vec4 a_color;
layout(location = 4) in float a_is_color;
uniform vec2 u_viewport;
out vec2 v_uv;
out vec4 v_color;
out float v_is_color;
void main() {
    vec2 pixel = a_rect.xy + a_corner * a_rect.zw;
    vec2 ndc = pixel / u_viewport * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    v_uv = mix(a_uv.xy, a_uv.zw, a_corner);
    v_color = a_color;
    v_is_color = a_is_color;
}
"""

    // The atlas holds premultiplied pixels: white coverage for mono glyphs, colors for emoji.
    // highp: mediump texture coordinates are too coarse for a 2048 px atlas on some GPUs.
    const val GLYPH_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D u_atlas;
in vec2 v_uv;
in vec4 v_color;
in float v_is_color;
out vec4 o_color;
void main() {
    vec4 texel = texture(u_atlas, v_uv);
    if (v_is_color > 0.5) {
        o_color = texel * v_color.a;
    } else {
        float coverage = texel.a * v_color.a;
        o_color = vec4(v_color.rgb * coverage, coverage);
    }
}
"""

    fun program(vertexSource: String, fragmentSource: String): Int {
        val vertex = compile(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fragment = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vertex)
        GLES30.glAttachShader(program, fragment)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES30.GL_TRUE) { "program link failed: ${GLES30.glGetProgramInfoLog(program)}" }
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES30.GL_TRUE) { "shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}" }
        return shader
    }
}
