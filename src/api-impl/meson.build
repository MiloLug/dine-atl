# SPDX-License-Identifier: MIT
hax_jar = custom_target('hax',
  output: 'hax.jar',
  depfile: 'hax.d',
  command: java_jar + [
    '--source', meson.current_source_dir(),
    '--source', framework_java,
    '--headers', jni_headers,
    '--output', '@OUTPUT@',
    '--depfile', '@DEPFILE@',
  ],
)
