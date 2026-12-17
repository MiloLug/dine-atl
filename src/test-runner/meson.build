# SPDX-License-Identifier: MIT
test_runner_jar = custom_target('test_runner',
  output: 'test_runner.jar',
  depfile: 'test_runner.d',
  command: java_jar + [
    '--source', meson.current_source_dir(),
    '--class-path', hax_jar,
    '--output', '@OUTPUT@',
    '--depfile', '@DEPFILE@',
  ],
)
