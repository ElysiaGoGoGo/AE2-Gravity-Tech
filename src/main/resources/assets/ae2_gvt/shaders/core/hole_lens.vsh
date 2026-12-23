#version 150

// Hole lens panel (see HoleRenderTypes / HoleRenderer). ENTITY format:
//   UV0      = position on the panel, in hole radii (camera-facing, so x right / y up on screen)
//   Color.r  = 1 for a white hole
//   Color.b  = 1 for a contained hole
//   Normal   = signed hole offset from the chamber centre, in blocks (each axis within [-1, 1])

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec2 local;
out vec4 flags;
out vec3 chamberOffset;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    local = UV0;
    flags = Color;
    chamberOffset = Normal + transpose(mat3(ModelViewMat)) * vec3(UV0 * 0.35, 0.0);
}
