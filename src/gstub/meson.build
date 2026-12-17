# SPDX-License-Identifier: MIT
gstub_jar = custom_target('gstub',
  output: 'gstub.jar',
  depfile: 'gstub.d',
  command: java_jar + [
    '--source', meson.current_source_dir(),
    '--class-path', hax_jar,
    '--output', '@OUTPUT@',
    '--depfile', '@DEPFILE@',
  ],
)
