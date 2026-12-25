/* SPDX-License-Identifier: MIT */
#ifndef GLES1_H
#define GLES1_H

#ifndef GL_GLEXT_PROTOTYPES
#define GL_GLEXT_PROTOTYPES
#endif
#include <GL/gl.h>
#include <GL/glext.h>

/* The OpenGL ES 1 functions that libGL.so.1 exports and the desktop headers don't declare. No package
 * here has GLES/gl.h. */

GLAPI void APIENTRY glAlphaFuncx(GLenum func, GLfixed ref);
GLAPI void APIENTRY glBindFramebufferOES(GLint target, GLint framebuffer);
GLAPI void APIENTRY glBindRenderbufferOES(GLint target, GLint renderbuffer);
GLAPI void APIENTRY glBlendEquationOES(GLint mode);
GLAPI void APIENTRY glBlendEquationSeparateOES(GLint modeRGB, GLint modeAlpha);
GLAPI void APIENTRY glBlendFuncSeparateOES(GLint srcRGB, GLint dstRGB, GLint srcAlpha, GLint dstAlpha);
GLAPI GLint APIENTRY glCheckFramebufferStatusOES(GLint target);
GLAPI void APIENTRY glClearColorx(GLfixed red, GLfixed green, GLfixed blue, GLfixed alpha);
GLAPI void APIENTRY glClearDepthx(GLfixed depth);
GLAPI void APIENTRY glClipPlanef(GLenum plane, const GLfloat *equation);
GLAPI void APIENTRY glClipPlanex(GLenum plane, const GLfixed *equation);
GLAPI void APIENTRY glColor4x(GLfixed red, GLfixed green, GLfixed blue, GLfixed alpha);
GLAPI void APIENTRY glCurrentPaletteMatrixOES(GLuint matrixpaletteindex);
GLAPI void APIENTRY glDeleteFramebuffersOES(GLint n, const GLuint *framebuffers);
GLAPI void APIENTRY glDeleteRenderbuffersOES(GLint n, const GLuint *renderbuffers);
GLAPI void APIENTRY glDepthRangex(GLfixed zNear, GLfixed zFar);
GLAPI void APIENTRY glDrawTexfOES(GLfloat x, GLfloat y, GLfloat z, GLfloat width, GLfloat height);
GLAPI void APIENTRY glDrawTexfvOES(const GLfloat *coords);
GLAPI void APIENTRY glDrawTexiOES(GLint x, GLint y, GLint z, GLint width, GLint height);
GLAPI void APIENTRY glDrawTexivOES(const GLint *coords);
GLAPI void APIENTRY glDrawTexsOES(GLshort x, GLshort y, GLshort z, GLshort width, GLshort height);
GLAPI void APIENTRY glDrawTexsvOES(const GLshort *coords);
GLAPI void APIENTRY glDrawTexxOES(GLfixed x, GLfixed y, GLfixed z, GLfixed width, GLfixed height);
GLAPI void APIENTRY glDrawTexxvOES(const GLfixed *coords);
GLAPI void APIENTRY glFogx(GLenum pname, GLfixed param);
GLAPI void APIENTRY glFogxv(GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glFramebufferRenderbufferOES(GLint target, GLint attachment, GLint renderbuffertarget, GLint renderbuffer);
GLAPI void APIENTRY glFramebufferTexture2DOES(GLint target, GLint attachment, GLint textarget, GLint texture, GLint level);
GLAPI void APIENTRY glFrustumf(GLfloat left, GLfloat right, GLfloat bottom, GLfloat top, GLfloat zNear, GLfloat zFar);
GLAPI void APIENTRY glFrustumx(GLfixed left, GLfixed right, GLfixed bottom, GLfixed top, GLfixed zNear, GLfixed zFar);
GLAPI void APIENTRY glGenFramebuffersOES(GLint n, GLuint *framebuffers);
GLAPI void APIENTRY glGenRenderbuffersOES(GLint n, GLuint *renderbuffers);
GLAPI void APIENTRY glGenerateMipmapOES(GLint target);
GLAPI void APIENTRY glGetClipPlanef(GLenum pname, GLfloat *eqn);
GLAPI void APIENTRY glGetClipPlanex(GLenum pname, GLfixed *eqn);
GLAPI void APIENTRY glGetFixedv(GLenum pname, GLfixed *params);
GLAPI void APIENTRY glGetFramebufferAttachmentParameterivOES(GLint target, GLint attachment, GLint pname, GLint *params);
GLAPI void APIENTRY glGetLightxv(GLenum light, GLenum pname, GLfixed *params);
GLAPI void APIENTRY glGetMaterialxv(GLenum face, GLenum pname, GLfixed *params);
GLAPI void APIENTRY glGetRenderbufferParameterivOES(GLint target, GLint pname, GLint *params);
GLAPI void APIENTRY glGetTexEnvxv(GLenum env, GLenum pname, GLfixed *params);
GLAPI void APIENTRY glGetTexGenfvOES(GLint coord, GLint pname, GLfloat *params);
GLAPI void APIENTRY glGetTexGenivOES(GLint coord, GLint pname, GLint *params);
GLAPI void APIENTRY glGetTexParameterxv(GLenum target, GLenum pname, GLfixed *params);
GLAPI GLboolean APIENTRY glIsFramebufferOES(GLint framebuffer);
GLAPI GLboolean APIENTRY glIsRenderbufferOES(GLint renderbuffer);
GLAPI void APIENTRY glLightModelx(GLenum pname, GLfixed param);
GLAPI void APIENTRY glLightModelxv(GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glLightx(GLenum light, GLenum pname, GLfixed param);
GLAPI void APIENTRY glLightxv(GLenum light, GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glLineWidthx(GLfixed width);
GLAPI void APIENTRY glLoadMatrixx(const GLfixed *m);
GLAPI void APIENTRY glLoadPaletteFromModelViewMatrixOES(void);
GLAPI void APIENTRY glMaterialx(GLenum face, GLenum pname, GLfixed param);
GLAPI void APIENTRY glMaterialxv(GLenum face, GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glMatrixIndexPointerOES(GLint size, GLenum type, GLsizei stride, const GLvoid *pointer);
GLAPI void APIENTRY glMultMatrixx(const GLfixed *m);
GLAPI void APIENTRY glMultiTexCoord4x(GLenum target, GLfixed s, GLfixed t, GLfixed r, GLfixed q);
GLAPI void APIENTRY glNormal3x(GLfixed nx, GLfixed ny, GLfixed nz);
GLAPI void APIENTRY glOrthof(GLfloat left, GLfloat right, GLfloat bottom, GLfloat top, GLfloat zNear, GLfloat zFar);
GLAPI void APIENTRY glOrthox(GLfixed left, GLfixed right, GLfixed bottom, GLfixed top, GLfixed zNear, GLfixed zFar);
GLAPI void APIENTRY glPointParameterx(GLenum pname, GLfixed param);
GLAPI void APIENTRY glPointParameterxv(GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glPointSizePointerOES(GLenum type, GLsizei stride, const GLvoid *pointer);
GLAPI void APIENTRY glPointSizex(GLfixed size);
GLAPI void APIENTRY glPolygonOffsetx(GLfixed factor, GLfixed units);
GLAPI void APIENTRY glRenderbufferStorageOES(GLint target, GLint internalformat, GLint width, GLint height);
GLAPI void APIENTRY glRotatex(GLfixed angle, GLfixed x, GLfixed y, GLfixed z);
GLAPI void APIENTRY glSampleCoveragex(GLfixed value, GLboolean invert);
GLAPI void APIENTRY glScalex(GLfixed x, GLfixed y, GLfixed z);
GLAPI void APIENTRY glTexEnvx(GLenum target, GLenum pname, GLfixed param);
GLAPI void APIENTRY glTexEnvxv(GLenum target, GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glTexGenfvOES(GLint coord, GLint pname, const GLfloat *params);
GLAPI void APIENTRY glTexGenivOES(GLint coord, GLint pname, const GLint *params);
GLAPI void APIENTRY glTexParameterx(GLenum target, GLenum pname, GLfixed param);
GLAPI void APIENTRY glTexParameterxv(GLenum target, GLenum pname, const GLfixed *params);
GLAPI void APIENTRY glTranslatex(GLfixed x, GLfixed y, GLfixed z);
GLAPI void APIENTRY glWeightPointerOES(GLint size, GLenum type, GLsizei stride, const GLvoid *pointer);

#endif
