#version 300 es
// Una pieza del control. La posición viene comprimida; la sombra de contacto viene horneada en cada vértice.
layout(location=0) in vec3 aPos; layout(location=1) in float aAo; layout(location=2) in vec3 aNor;
uniform mat4 uView, uProj, uModel, uPart;
out vec3 vPos, vNor, vObj, vOn; out float vAo;
void main(){
    vec4 o = uPart * vec4(aPos * 1.63835, 1.0); vec4 w = uModel * o;
    vObj = aPos * 1.63835; vOn = aNor; vPos = w.xyz; vNor = mat3(uModel) * mat3(uPart) * aNor; vAo = aAo; gl_Position = uProj * uView * w;
}
