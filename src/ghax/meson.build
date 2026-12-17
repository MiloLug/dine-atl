# SPDX-License-Identifier: MIT
ghax_jar = custom_target('ghax',
  output: 'ghax.jar',
  depfile: 'ghax.d',
  command: java_jar + [
    '--source', meson.current_source_dir(),
    '--class-path', hax_jar,
    '--output', '@OUTPUT@',
    '--depfile', '@DEPFILE@',
  ],
)
