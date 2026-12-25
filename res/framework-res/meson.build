# SPDX-License-Identifier: MIT
framework_res = custom_target('framework-res',
  output: ['framework-res.apk', 'java'],
  depfile: 'framework-res.d',
  depend_files: files('../../build-aux/java_jar.py'),  # framework_res.py imports it
  command: [
    find_program('../../build-aux/framework_res.py'),
    '--aapt2', find_program('aapt2'),
    '--source', meson.current_source_dir(),
    '--output', '@OUTPUT0@',
    '--java', '@OUTPUT1@',
    '--depfile', '@DEPFILE@',
  ],
  install: true,
  install_dir: [dex_dir, false],
)
framework_java = framework_res[1]
