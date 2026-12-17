project('android_translation_layer', 'c', meson_version: '>=1.8', default_options: ['b_lundef=false'])

fs = import('fs')

incdir_dep = declare_dependency(include_directories: '.')
add_project_dependencies(incdir_dep, language: 'c')

cc = meson.get_compiler('c')
dir_base = meson.current_source_dir()
builddir_base = meson.current_build_dir()
# Apple builds are cross builds producing an archive: the cross file puts ART's headers (jni.h,
# androidfw) on the include path, sqlite3.h comes with the SDK, the app links the libraries
apple = host_machine.system() in ['darwin', 'ios']
if apple
  libart_dep = declare_dependency()
  art_incdir_dep = declare_dependency()
  jni_dep = declare_dependency()
  sqlite3_dep = cc.find_library('sqlite3', has_headers: 'sqlite3.h')
else
  # before jni: meson finds JNI through the Java compiler
  add_languages('java')
  libart_dep = dependency('art-standalone')
  art_incdir_dep = declare_dependency(include_directories: libart_dep.get_variable(pkgconfig: 'includedir'))
  jni_dep = dependency('jni')
  sqlite3_dep = dependency('sqlite3')
endif

host_backend = get_option('host')
loop_backend = get_option('loop')
ui_backend = get_option('ui')
gfx_backend = get_option('gfx')
device_backend = get_option('device')
system_backend = get_option('system')
shell_backend = get_option('shell')
media_backend = get_option('media')

# the legacy GTK natives need the whole desktop set: GTK host and ui, glib loop, GSK drawing
desktop = ui_backend == 'gtk'
if (host_backend == 'gtk') != desktop or (gfx_backend == 'gsk') != desktop or (desktop and loop_backend != 'glib')
  error('host=gtk, ui=gtk, gfx=gsk and loop=glib go together')
endif
if host_backend == 'cli' and ui_backend != 'headless'
  error('host=cli takes its -c input lines to ui=headless')
endif
if (loop_backend == 'cfrunloop') != apple
  error('loop=cfrunloop is the loop for Apple targets, and only for them')
endif
if (ui_backend == 'uikit') != (gfx_backend == 'coregraphics')
  error('ui=uikit draws with gfx=coregraphics, and only it does')
endif
if ui_backend == 'uikit'
  if not apple
    error('ui=uikit is for Apple targets')
  endif
  add_languages('objc', native: false)
  add_project_dependencies(incdir_dep, language: 'objc')
  add_project_arguments('-fobjc-arc', language: 'objc')
endif
if device_backend == 'desktop-linux' and not desktop
  error('device=desktop-linux needs the desktop build, ui=gtk')
endif
if device_backend == 'ios' and ui_backend != 'uikit'
  error('device=ios needs ui=uikit')
endif
if system_backend == 'desktop-linux' and not desktop
  error('system=desktop-linux needs the desktop build, ui=gtk')
endif
if system_backend == 'ios' and ui_backend != 'uikit'
  error('system=ios needs ui=uikit')
endif
if shell_backend == 'desktop-linux' and not desktop
  error('shell=desktop-linux needs the desktop build, ui=gtk')
endif
if shell_backend == 'ios' and ui_backend != 'uikit'
  error('shell=ios needs ui=uikit')
endif
if media_backend == 'desktop-linux' and not desktop
  error('media=desktop-linux needs the desktop build, ui=gtk')
endif
if media_backend == 'ios' and ui_backend != 'uikit'
  error('media=ios needs ui=uikit')
endif

test_hooks = get_option('test_hooks')
if test_hooks
  add_project_arguments('-DATL_TEST_HOOKS', language: ui_backend == 'uikit' ? ['c', 'objc'] : 'c')
endif

# Matrix: desktop links the graphene gtk4 uses; other builds the wrap without GObject, so no glib.
# Apple apps link the installed libgraphene-1.0.a beside the archive.
if desktop
  graphene_dep = dependency('graphene-1.0')
else
  graphene_dep = subproject('graphene', default_options: ['gobject_types=false', 'introspection=disabled',
                                                          'tests=false', 'installed_tests=false',
                                                          'default_library=static']).get_variable('graphene_dep')
endif

# hax.jar's javac writes src/api-impl-jni/generated_headers, which the C natives include
jni_headers_dep = declare_dependency()
if not meson.is_cross_build()
  bootclasspath_dir = libart_dep.get_variable(pkgconfig: 'libdir') / 'java'
  bootclasspath = bootclasspath_dir / 'core-all_classes.jar' + ':' + bootclasspath_dir / 'core-junit_classes.jar' + ':' + bootclasspath_dir / 'junit-runner_classes.jar'
  java_jar = [find_program('build-aux/java_jar.py'), '--javac', find_program('javac').full_path(), '--boot-class-path', bootclasspath]
  jni_headers = dir_base / 'src/api-impl-jni/generated_headers'
  subdir('src/api-impl')
  jni_headers_dep = declare_dependency(sources: hax_jar)
endif

# typed wrappers for C's calls into Java; a cross build takes them from the native build, beside its jars
jni_calls_inc = include_directories('src/jni_calls')
if meson.is_cross_build()
  jni_calls_dir = get_option('jni_calls_dir')
  jni_calls_src = files(jni_calls_dir / 'jni_calls.c')
  jni_calls_dep = declare_dependency(include_directories: jni_calls_inc, compile_args: '-I' + jni_calls_dir)
else
  core_jar = bootclasspath_dir / 'core-all_classes.jar'
  jni_calls = custom_target('jni_calls',
                            input: ['src/jni_calls/jni_calls.list', hax_jar],
                            output: ['jni_calls.h', 'jni_calls.c'],
                            depend_files: core_jar,
                            command: [find_program('build-aux/jni_calls.py'), '--list', '@INPUT0@', '--header', '@OUTPUT0@',
                                      '--source', '@OUTPUT1@', '@INPUT1@', core_jar],
                            install: true, install_dir: get_option('includedir') / 'atl')
  jni_calls_src = jni_calls[1]
  jni_calls_dep = declare_dependency(sources: jni_calls[0], include_directories: [jni_calls_inc, include_directories('.')])
endif
jni_calls_srcs = [jni_calls_src, 'src/jni_calls/jni_calls_rt.c']

# code shared by every build: JNI, ART/libcore, androidfw, sqlite, graphene and libc only
atl_shared = static_library('atl_shared', jni_calls_srcs + [
	'src/api-impl-jni/android_atl_ATLInstaller.c',
	'src/api-impl-jni/android_atl_ATLPaths.c',
	'src/api-impl-jni/android_content_res_AssetManager.c',
	'src/api-impl-jni/android_os_SystemClock.c',
	'src/api-impl-jni/android_util_Log.c',
	'src/api-impl-jni/content/android_content_res_StringBlock.c',
	'src/api-impl-jni/content/android_content_res_XmlBlock.c',
	'src/api-impl-jni/database/android_database_SQLiteCommon.c',
	'src/api-impl-jni/database/android_database_SQLiteConnection.c',
	'src/api-impl-jni/database/android_database_SQLiteGlobal.c',
	'src/api-impl-jni/android_os_MessageQueue.c',
	'src/api-impl-jni/os/android_os_Process.c',
	'src/api-impl-jni/util.c',
	'src/shared/access_service.c',
	'src/shared/activity.c',
	'src/shared/alert.c',
	'src/shared/app.c',
	'src/shared/android_app_Dialog.c',
	'src/shared/android_app_WallpaperManager.c',
	'src/shared/android_atl_ATLCanvas.c',
	'src/shared/android_atl_ATLAudioFocus.c',
	'src/shared/android_atl_ATLClipboard.c',
	'src/shared/android_atl_ATLKeystore.c',
	'src/shared/android_atl_ATLPermissions.c',
	'src/shared/android_atl_ATLPickedFiles.c',
	'src/shared/android_atl_ATLPush.c',
	'src/shared/android_atl_ATLShell.c',
	'src/shared/android_content_Context.c',
	'src/shared/android_graphics_Bitmap.c',
	'src/shared/android_graphics_BitmapFactory.c',
	'src/shared/android_graphics_Matrix.c',
	'src/shared/android_graphics_NinePatch.c',
	'src/shared/android_graphics_Paint.c',
	'src/shared/android_graphics_Path.c',
	'src/shared/android_graphics_Region.c',
	'src/shared/android_graphics_Shader.c',
	'src/shared/android_graphics_drawable_BitmapDrawable.c',
	'src/shared/android_graphics_drawable_Drawable.c',
	'src/shared/android_graphics_drawable_DrawableContainer.c',
	'src/shared/android_graphics_drawable_NinePatchDrawable.c',
	'src/shared/android_hardware_SystemSensorManager.c',
	'src/shared/android_location_LocationManager.c',
	'src/shared/android_media_AudioManager.c',
	'src/shared/android_media_AudioRecord.c',
	'src/shared/android_media_AudioTrack.c',
	'src/shared/android_media_SoundPool.c',
	'src/shared/android_net_ConnectivityManager.c',
	'src/shared/android_opengl_GLES20.c',
	'src/shared/android_os_SystemVibrator.c',
	'src/shared/android_text_Layout.c',
	'src/shared/android_view_View.c',
	'src/shared/android_view_ViewGroup.c',
	'src/shared/android_view_ViewTreeObserver.c',
	'src/shared/android_view_Window.c',
	'src/shared/android_widget_Button.c',
	'src/shared/android_widget_EditText.c',
	'src/shared/android_widget_ImageView.c',
	'src/shared/android_widget_PopupMenu.c',
	'src/shared/android_widget_ProgressBar.c',
	'src/shared/android_widget_ScrollView.c',
	'src/shared/android_widget_TextView.c',
	'src/shared/android_widget_Toast.c',
	'src/shared/bitmap.c',
	'src/shared/clipboard_service.c',
	'src/shared/connectivity_service.c',
	'src/shared/device_delivery.c',
	'src/shared/fd_path.c',
	'src/shared/input.c',
	'src/shared/insets.c',
	'src/shared/location_service.c',
	'src/shared/media_clock.c',
	'src/shared/media_focus.c',
	'src/shared/media_service.c',
	'src/shared/night.c',
	'src/shared/ninepatch.c',
	'src/shared/path.c',
	'src/shared/permissions_reset.c',
	'src/shared/picked_files.c',
	'src/shared/pointers.c',
	'src/shared/push_service.c',
	'src/shared/region.c',
	'src/shared/sensor_service.c',
	'src/shared/shader.c',
	'src/shared/startup.c',
	'src/shared/text.c',
	'src/shared/upcall.c',
	'src/shared/vibrator_service.c',
	'src/shared/windows.c',
] + (test_hooks ? ['src/shared/android_atl_ATLTestHooks.c', 'src/shared/device_hooks.c', 'src/shared/media_hooks.c',
                    'src/shared/system_hooks.c', 'src/shared/shell_hooks.c', 'src/shared/test_hooks.c'] : []),
   dependencies: [jni_dep, sqlite3_dep, art_incdir_dep, graphene_dep, jni_headers_dep, jni_calls_dep],
   c_args: ['-D_LARGEFILE64_SOURCE'] + (desktop ? ['-DATL_LIBANDROID'] : []))

backend_libs = []
legacy_srcs = []
legacy_deps = []
legacy_link_with = []
legacy_link_args = []
legacy_c_args = []

if desktop
  gnome = import('gnome')

  marshal_files = gnome.genmarshal('marshal',
  	sources: 'src/api-impl-jni/widgets/marshal.list',
  	valist_marshallers: true,
  	internal: true,
  )

  mpris = gnome.gdbus_codegen('mpris-dbus',
                              'src/api-impl-jni/media/org.mpris.MediaPlayer2.xml',
                              interface_prefix: 'org.mpris')

  extra_deps = []
  extra_jni_srcs = []

  layer_shell_dep = dependency('gtk4-layer-shell-0', required : false)
  if layer_shell_dep.found()
    extra_deps = [ layer_shell_dep ]
    extra_jni_srcs = [ 'src/api-impl-jni/app/android_atl_ATLKeyboardDialog.c' ]
    legacy_c_args += '-DATL_HAS_OSK'
  endif

  # libandroid
  libandroid_so = shared_library('android', [
                                            	'src/libandroid/asset_manager.c',
                                            	'src/libandroid/bitmap.c',
                                            	'src/libandroid/configuration.c',
                                            	'src/libandroid/egl.c',
                                            	'src/libandroid/input.c',
                                            	'src/libandroid/looper.c',
                                            	'src/libandroid/media.c',
                                            	'src/libandroid/native_window.c',
                                            	'src/libandroid/sensor.c',
                                            	'src/libandroid/trace.c',
                                            ],
                                            install: true,
                                            soversion: 0,
                                            dependencies: [
                                            	dependency('gtk4'), dependency('jni'), dependency('vulkan'), dependency('openxr').partial_dependency(includes: true),
                                            	art_incdir_dep, jni_calls_dep
                                            ],
                                            c_args: [
                                            	'-D_LARGEFILE64_SOURCE',
                                            	'-D__INTRODUCED_IN(api)=',  # the NDK headers' macro, unknown to glibc
                                            ],
                                            link_args : [
                                            	'-Wl,-z,lazy',  # outdated Nvidia driver version 340 lacks EGL symbols
                                            ])

  # wayland protocols for osk
  subdir('protocol')

  # natives not yet behind a slot, built only with ui=gtk
  legacy_srcs = [
    'src/api-impl-jni/android_app_NativeActivity.c',
    'src/api-impl-jni/android_opengl_GLES20.c',
    'src/api-impl-jni/android_opengl_GLUtils.c',
    'src/api-impl-jni/android_os_MemoryFile.c',
    'src/api-impl-jni/android_view_Window.c',
    'src/api-impl-jni/app/android_app_NotificationManager.c',
    'src/api-impl-jni/android_inputmethodservice_InputMethodService.c',
    'src/api-impl-jni/AssetInputStream.c',
    'src/api-impl-jni/com_google_android_gles_jni_GLImpl.c',
    'src/api-impl-jni/egl/com_google_android_gles_jni_EGLImpl.c',
    'src/api-impl-jni/gtk_util.c',
    'src/api-impl-jni/graphics/android_atl_ATLCanvas.c',
    'src/api-impl-jni/graphics/android_view_RenderNode.c',
    'src/api-impl-jni/graphics/android_graphics_drawable_Drawable.c',
    'src/api-impl-jni/media/android_media_MediaCodec.c',
    'src/api-impl-jni/media/android_media_MediaPlayer.c',
    'src/api-impl-jni/media/android_media_session_MediaSession.c',
    'src/api-impl-jni/views/android_view_inputmethod_InputMethodManager.c',
    'src/api-impl-jni/views/android_view_View.c',
    'src/api-impl-jni/widgets/WrapperWidget.c',
    'src/api-impl-jni/widgets/android_view_SurfaceView.c',
    'src/api-impl-jni/widgets/android_webkit_WebView.c',
    'src/api-impl-jni/widgets/android_widget_DatePicker.c',
    'src/api-impl-jni/widgets/android_widget_Spinner.c',
    'src/api-impl-jni/widgets/android_widget_SeekBar.c',
    'src/api-impl-jni/widgets/android_widget_TimePicker.c',
    mpris,
    wl_proto_sources,
    extra_jni_srcs,
    marshal_files,
  ]
  legacy_deps = [
  	extra_deps,
  	dependency('gtk4', version: '>=4.22'), dependency('gl'), dependency('egl'), dependency('wayland-client'),
  	dependency('gio-unix-2.0'), dependency('libavcodec', version: '>=59'), dependency('libdrm'),
  	dependency('libswscale'), dependency('webkitgtk-6.0'),
  ]
  legacy_link_with = [libandroid_so]
endif

if loop_backend == 'glib'
  backend_libs += static_library('atl_loop_glib', 'src/backends/loop/glib/loop.c',
                                 dependencies: dependency('glib-2.0'), link_with: libandroid_so)
elif loop_backend == 'cfrunloop'
  backend_libs += static_library('atl_loop_cfrunloop', 'src/backends/loop/cfrunloop/loop.c')
else
  backend_libs += static_library('atl_loop_poll', 'src/backends/loop/poll/loop.c',
                                 dependencies: dependency('threads'))
endif
if loop_backend == 'glib'
  test('loop', executable('loop-test', ['tests/loop/loop_test.c', 'src/backends/loop/glib/loop.c'],
                          c_args: '-DLOOP_GLIB', dependencies: dependency('glib-2.0')))
elif loop_backend == 'poll'
  test('loop', executable('loop-test', ['tests/loop/loop_test.c', 'src/backends/loop/poll/loop.c'],
                          dependencies: dependency('threads')))
endif

if not apple
  test('pointers', executable('pointers-test', ['tests/loop/pointers_test.c', 'src/shared/pointers.c']))
endif

if host_backend == 'gtk'
  backend_libs += static_library('atl_host_gtk', ['src/backends/host/gtk/host.c', 'src/backends/host/gtk/intents.c',
                                                  'src/backends/host/gtk/android_atl_GVariantBuilderParcel.c',
                                                  'src/backends/host/gtk/android_atl_GVariantIterParcel.c'],
                                 dependencies: [dependency('gtk4'), jni_dep, jni_headers_dep, jni_calls_dep])
elif host_backend == 'cli'
  backend_libs += static_library('atl_host_cli', 'src/backends/host/cli/host.c')
endif

records_srcs = ['src/backends/ui/records/ui.c'] + (test_hooks ? ['src/backends/ui/records/dump.c'] : [])
if ui_backend == 'headless'
  backend_libs += static_library('atl_ui_headless', records_srcs + ['src/backends/ui/headless/dialog.c', 'src/backends/ui/headless/edit.c', 'src/backends/ui/headless/input.c', 'src/backends/ui/headless/menu.c', 'src/backends/ui/headless/toast.c', 'src/backends/ui/headless/views.c'])
elif ui_backend == 'uikit'
  backend_libs += static_library('atl_ui_uikit', records_srcs + ['src/backends/ui/uikit/dialog.m', 'src/backends/ui/uikit/input.m', 'src/backends/ui/uikit/keys.m', 'src/backends/ui/uikit/menu.m', 'src/backends/ui/uikit/panel.m', 'src/backends/ui/uikit/toast.m', 'src/backends/ui/uikit/view.m'])
else
  backend_libs += static_library('atl_ui_gtk', [
                                   'src/api-impl-jni/views/AndroidLayout.c',
                                   'src/backends/ui/gtk/dialog.c',
                                   'src/backends/ui/gtk/display.c',
                                   'src/backends/ui/gtk/edit.c',
                                   'src/backends/ui/gtk/input.c',
                                   'src/backends/ui/gtk/menu.c',
                                   'src/backends/ui/gtk/text.c',
                                   'src/backends/ui/gtk/toast.c',
                                   'src/backends/ui/gtk/view.c',
                                   'src/backends/ui/gtk/widgets.c',
                                   'src/backends/ui/gtk/window.c',
                                 ] + (test_hooks ? ['src/backends/ui/gtk/agent.c', 'src/backends/ui/gtk/dump.c'] : []),
                                 dependencies: [dependency('gtk4'), dependency('libportal'), dependency('jni'), jni_calls_dep])
endif

record_srcs = ['src/backends/gfx/record/canvas.c', 'src/backends/gfx/record/paint.c']
if gfx_backend == 'record'
  backend_libs += static_library('atl_gfx_record', record_srcs + ['src/backends/gfx/cairo/painter.c', 'src/backends/gfx/record/bitmap.c', 'src/backends/gfx/record/painter.c',
                                                                  'src/backends/gfx/record/text.c'],
                                 dependencies: [graphene_dep, dependency('libpng'), dependency('cairo')])
elif gfx_backend == 'coregraphics'
  # record's lists, replayed by uikit's layers
  backend_libs += static_library('atl_gfx_coregraphics', record_srcs + ['src/backends/gfx/coregraphics/bitmap.c',
                                                                        'src/backends/gfx/coregraphics/draw.c',
                                                                        'src/backends/gfx/coregraphics/painter.c',
                                                                        'src/backends/gfx/coregraphics/text.c'],
                                 dependencies: graphene_dep)
else
  backend_libs += static_library('atl_gfx_gsk', ['src/backends/gfx/cairo/painter.c', 'src/backends/gfx/gsk/bitmap.c', 'src/backends/gfx/gsk/canvas.c',
                                  'src/backends/gfx/gsk/container.c', 'src/backends/gfx/gsk/ninepatch.c', 'src/backends/gfx/gsk/paint.c',
                                  'src/backends/gfx/gsk/painter.c', 'src/backends/gfx/gsk/path.c', 'src/backends/gfx/gsk/text.c'],
                                 dependencies: [dependency('gtk4'), dependency('jni')])
endif

# one copy for every slot's none backend: each lib listing it would define it twice under link_whole
if 'none' in [device_backend, system_backend, shell_backend, media_backend]
  backend_libs += static_library('atl_none_log', 'src/backends/none_log.c')
endif

device_none_srcs = ['src/backends/device/none/access.c', 'src/backends/device/none/connectivity.c',
                    'src/backends/device/none/location.c', 'src/backends/device/none/sensors.c',
                    'src/backends/device/none/vibrator.c']
if device_backend == 'desktop-linux'
  backend_libs += static_library('atl_device_desktop_linux', ['src/backends/device/desktop-linux/access.c',
                                                             'src/backends/device/desktop-linux/connectivity.c',
                                                             'src/backends/device/desktop-linux/location.c',
                                                             'src/backends/device/desktop-linux/sensors.c',
                                                             'src/backends/device/desktop-linux/vibrator.c'],
                                 dependencies: [dependency('glib-2.0'), dependency('gio-2.0'), dependency('gudev-1.0'),
                                                dependency('libportal'), graphene_dep])
elif device_backend == 'ios'
  backend_libs += static_library('atl_device_ios', ['src/backends/device/ios/access.m', 'src/backends/device/ios/connectivity.m',
                                                    'src/backends/device/ios/location.m', 'src/backends/device/ios/sensors.m',
                                                    'src/backends/device/ios/vibrator.m'])
else
  backend_libs += static_library('atl_device_none', device_none_srcs)
endif
if not apple
  test('device-none', executable('device-none-test', ['tests/device/none_test.c', 'src/backends/none_log.c'] + device_none_srcs))
  test('device-delivery', executable('device-delivery-test',
                                     jni_calls_srcs + ['tests/device/delivery_test.c', 'src/shared/device_delivery.c'],
                                     dependencies: [jni_dep, jni_calls_dep, dependency('threads')]))
  test('device-hooks', executable('device-hooks-test', ['tests/device/hooks_test.c', 'src/shared/device_hooks.c'],
                                  c_args: '-DATL_TEST_HOOKS', dependencies: dependency('threads')))
  test('device-access', executable('device-access-test', ['tests/device/access_test.c', 'src/shared/access_service.c'],
                                   c_args: '-UATL_TEST_HOOKS', dependencies: dependency('threads')))
  test('device-connectivity', executable('device-connectivity-test', ['tests/device/connectivity_test.c',
                                                                    'src/shared/connectivity_service.c'],
                                         dependencies: dependency('threads')))
  test('device-sensors', executable('device-sensors-test', ['tests/device/sensors_test.c', 'src/shared/sensor_service.c'],
                                    c_args: '-UATL_TEST_HOOKS', dependencies: dependency('threads')))
  test('device-location', executable('device-location-test', ['tests/device/location_test.c', 'src/shared/location_service.c'],
                                     c_args: '-UATL_TEST_HOOKS', dependencies: [dependency('threads'), cc.find_library('m')]))
  test('device-vibrator', executable('device-vibrator-test', ['tests/device/vibrator_test.c', 'src/shared/vibrator_service.c'],
                                     c_args: ['-UATL_TEST_HOOKS', '-DDEVICE_VIBRATOR_ON_MAX_MS=1000'],
                                     dependencies: dependency('threads')))
  ndk_args = ['-D_LARGEFILE64_SOURCE', '-D__INTRODUCED_IN(api)=']
  test('libandroid-trace', executable('libandroid-trace-test', ['tests/libandroid/trace_test.c', 'src/libandroid/trace.c'],
                                      c_args: ndk_args, dependencies: art_incdir_dep))
  test('libandroid-configuration', executable('libandroid-configuration-test', ['tests/libandroid/configuration_test.c',
                                                                                'src/libandroid/configuration.c'],
                                              c_args: ndk_args,
                                              dependencies: [art_incdir_dep, cc.find_library('androidfw', dirs: libart_dep.get_variable(pkgconfig: 'libdir') / 'art')]))
  test('libandroid-sensor', executable('libandroid-sensor-test', ['tests/libandroid/sensor_test.c', 'src/libandroid/sensor.c',
                                                                  'src/shared/sensor_service.c'],
                                       c_args: ndk_args + '-UATL_TEST_HOOKS',
                                       dependencies: [jni_dep, art_incdir_dep, dependency('threads')]))
  if device_backend == 'desktop-linux'
    test('device-desktop-access', executable('device-desktop-access-test', ['tests/device/desktop_access_test.c',
                                                                          'src/backends/device/desktop-linux/access.c']))
    test('device-iio', executable('device-iio-test', ['tests/device/iio_test.c', 'src/backends/device/desktop-linux/sensors.c'],
                                  c_args: '-DIIO_DEVICES="' + meson.current_build_dir() / 'iio-test' + '"',
                                  dependencies: [dependency('glib-2.0'), graphene_dep, dependency('threads')]))
    # a private bus with no service dirs: the installed portal never starts in place of the test's
    test('device-portal', find_program('dbus-run-session'),
         args: ['--config-file', files('tests/device/portal-bus.conf'), '--',
                executable('device-portal-test', ['tests/device/portal_test.c', 'src/backends/device/desktop-linux/location.c'],
                           dependencies: [dependency('gio-2.0'), dependency('libportal'), dependency('threads')])])
  endif
endif

system_none_srcs = ['src/backends/system/none/clipboard.c', 'src/backends/system/none/keystore.c',
                    'src/backends/system/none/push.c', 'src/backends/system/none/wallpaper.c']
if system_backend == 'desktop-linux'
  unifiedpush_distributor = gnome.gdbus_codegen('unifiedpush-distributor',
                                                'src/backends/system/desktop-linux/org.unifiedpush.Distributor1.xml',
                                                interface_prefix: 'org.unifiedpush')
  unifiedpush_connector = gnome.gdbus_codegen('unifiedpush-connector',
                                              'src/backends/system/desktop-linux/org.unifiedpush.Connector1.xml',
                                              interface_prefix: 'org.unifiedpush')
  backend_libs += static_library('atl_system_desktop_linux', ['src/backends/system/desktop-linux/clipboard.c',
                                                             'src/backends/system/desktop-linux/keystore.c',
                                                             'src/backends/system/desktop-linux/push.c',
                                                             'src/backends/system/desktop-linux/wallpaper.c',
                                                             unifiedpush_distributor, unifiedpush_connector],
                                 dependencies: [dependency('gtk4'), dependency('libsecret-1'), dependency('libportal')])
elif system_backend == 'ios'
  backend_libs += static_library('atl_system_ios', ['src/backends/system/ios/clipboard.m', 'src/backends/system/ios/keystore.m',
                                                    'src/backends/system/ios/push.c', 'src/backends/system/ios/wallpaper.c'])
else
  backend_libs += static_library('atl_system_none', system_none_srcs)
endif
if not apple
  test('system-none', executable('system-none-test', ['tests/system/none_test.c', 'src/backends/none_log.c'] + system_none_srcs,
                                 dependencies: dependency('threads')))
  test('system-hooks', executable('system-hooks-test', ['tests/system/hooks_test.c', 'src/shared/system_hooks.c'],
                                  c_args: '-DATL_TEST_HOOKS', dependencies: dependency('threads')))
endif

shell_none_srcs = ['src/backends/shell/none/open.c']
if shell_backend == 'desktop-linux'
  backend_libs += static_library('atl_shell_desktop_linux', ['src/backends/shell/desktop-linux/mime.c',
                                                            'src/backends/shell/desktop-linux/open.c',
                                                            'src/backends/shell/desktop-linux/pick.c',
                                                            'src/backends/shell/desktop-linux/share.c'],
                                 dependencies: [dependency('gtk4'), dependency('libportal')])
elif shell_backend == 'ios'
  backend_libs += static_library('atl_shell_ios', ['src/backends/shell/ios/mime.m', 'src/backends/shell/ios/open.m',
                                                  'src/backends/shell/ios/pick.m', 'src/backends/shell/ios/presenter.m',
                                                  'src/backends/shell/ios/share.m'])
else
  backend_libs += static_library('atl_shell_none', shell_none_srcs)
endif
if not apple
  test('shell-none', executable('shell-none-test', ['tests/shell/none_test.c', 'src/backends/none_log.c'] + shell_none_srcs))
  test('shell-hooks', executable('shell-hooks-test', ['tests/shell/hooks_test.c', 'src/shared/shell_hooks.c'],
                                 c_args: '-DATL_TEST_HOOKS', dependencies: dependency('threads')))
  test('shell-fd-path', executable('shell-fd-path-test', ['tests/shell/fd_path_test.c', 'src/shared/fd_path.c']))
  test('shell-picked-files', executable('shell-picked-files-test', ['tests/shell/picked_files_test.c', 'src/shared/picked_files.c'],
                                        c_args: '-UATL_TEST_HOOKS', dependencies: dependency('threads')))
endif

media_none_srcs = ['src/backends/media/none/in.c', 'src/backends/media/none/out.c', 'src/backends/media/none/session.c',
                   'src/backends/media/none/sound.c']
if media_backend == 'desktop-linux'
  backend_libs += static_library('atl_media_desktop_linux', ['src/backends/media/desktop-linux/in.c',
                                                              'src/backends/media/desktop-linux/out.c',
                                                              'src/backends/media/desktop-linux/sound.c',
                                                              'src/backends/media/desktop-linux/stub.c',
                                                              'src/backends/media/desktop-linux/volume.c'],
                                 dependencies: [dependency('alsa'), dependency('gtk4'), dependency('threads'), cc.find_library('m')])
elif media_backend == 'ios'
  backend_libs += static_library('atl_media_ios', ['src/backends/media/ios/in.m', 'src/backends/media/ios/out.m',
                                                   'src/backends/media/ios/session.m',
                                                   'src/backends/media/ios/sound.m',
                                                   'src/backends/media/ios/volume.m'],
                                 dependencies: [subproject('stb').get_variable('stb_vorbis_dep')])
else
  backend_libs += static_library('atl_media_none', media_none_srcs)
endif
if not apple
  test('media-none', executable('media-none-test', ['tests/media/none_test.c', 'src/backends/none_log.c', 'src/shared/media_clock.c']
                                                  + media_none_srcs, dependencies: dependency('threads')))
  test('media-hooks', executable('media-hooks-test', ['tests/media/hooks_test.c', 'src/shared/media_hooks.c', 'src/shared/media_clock.c'],
                                 c_args: '-DATL_TEST_HOOKS', dependencies: dependency('threads')))
  test('media-focus', executable('media-focus-test', ['tests/media/focus_test.c', 'src/shared/media_focus.c'],
                                 dependencies: dependency('threads')))
  test('media-service', executable('media-service-test', ['tests/media/service_test.c', 'src/shared/media_service.c',
                                                          'src/shared/media_clock.c'],
                                   c_args: '-UATL_TEST_HOOKS', dependencies: dependency('threads')))
endif

if host_backend == 'embedded'
  # the app links it statically: no dlopen, natives are found in the app image
  static_library('translation_layer_main', 'src/backends/host/embedded/embedded.c',
                 link_whole: [atl_shared] + backend_libs,
                 dependencies: [jni_dep, art_incdir_dep],
                 include_directories: 'src/shared', # atl_embedded.h's "nav.h", installed next to it
                 install: true)
  install_headers('src/backends/host/embedded/atl_embedded.h', 'src/shared/nav.h', subdir: 'atl')
  if ui_backend == 'uikit'
    install_headers('src/backends/ui/uikit/surface.h', subdir: 'atl')
  endif
else
  if not desktop
    # a missing slot function or stray reference fails here instead of at ART's RTLD_NOW load;
    # the desktop build resolves symbols from the gtk executable at run time
    legacy_deps += [cc.find_library('log', dirs: libart_dep.get_variable(pkgconfig: 'libdir') / 'art'), cc.find_library('m')]
    legacy_link_args += '-Wl,--no-undefined'
  endif

  libtranslationlayer_so = shared_library('translation_layer_main', legacy_srcs,
  	link_whole: [atl_shared] + backend_libs,
  	install: true,
  	install_dir: get_option('libdir') / 'java/dex/android_translation_layer/natives',
  	install_rpath: '$ORIGIN/:' + get_option('prefix') / get_option('libdir') / 'art',
  	dependencies: [jni_dep, sqlite3_dep, libart_dep, jni_headers_dep, jni_calls_dep] + legacy_deps,
  	link_with: legacy_link_with,
  	link_args: legacy_link_args,
  	c_args: ['-D_LARGEFILE64_SOURCE'] + legacy_c_args)
endif

if host_backend == 'gtk'
  # atl.gresources.xml
  resources = gnome.compile_resources('com.gitlab.android_translation_layer.android_translation_layer', files('src/main-executable/atl.gresource.xml'))

  executable('android-translation-layer', [
                                          	'src/main-executable/main.c',
                                          	'src/main-executable/actions.c',
                                          	'src/main-executable/back_button.c',
                                          	'src/main-executable/bionic_compat.c',
                                          	'src/main-executable/libc_bio_path_overrides.c',
                                          	'src/shared/host_linux.c',
                                          	resources
                                          ],
                                          install: true,
                                          dependencies: [
                                          	dependency('gtk4'), jni_dep, jni_calls_dep, declare_dependency(link_with: libtranslationlayer_so), libart_dep, dependency('dl'), cc.find_library('dl_bio'), cc.find_library('c_bio'), dependency('libportal'), dependency('fontconfig'),
                                          ],
                                          link_args: [
                                          	'-rdynamic'
                                          ],
                                          install_rpath: get_option('prefix') / get_option('libdir') / 'art' + ':' +
                                                         get_option('prefix') / get_option('libdir') / 'java/dex/android_translation_layer/natives',
                                          c_args: [
  						'-DINSTALL_DATADIR="'+join_paths(get_option('prefix'), get_option('datadir'))+'"'
                                          ])
endif

if host_backend == 'cli'
  executable('android-translation-layer', [
               'src/backends/host/cli/main.c',
               'src/main-executable/bionic_compat.c',
               'src/shared/host_linux.c',
             ],
             dependencies: [jni_dep, jni_calls_dep, declare_dependency(link_with: libtranslationlayer_so), libart_dep, cc.find_library('dl_bio')],
             install: true,
             install_rpath: get_option('prefix') / get_option('libdir') / 'art' + ':' +
                            get_option('prefix') / get_option('libdir') / 'java/dex/android_translation_layer/natives')
endif

# Java runs on the build machine; a cross build takes the jars and JNI headers from a native build
if not meson.is_cross_build()
  # dex: d8 plus a manifest (see build-aux/d8-jar.sh)
  d8_jar = find_program('build-aux/d8-jar.sh')

  # api-impl.jar
  custom_target('api-impl.jar', build_by_default: true, input: [hax_jar], output: ['api-impl.jar'],
                install: true,
                install_dir : get_option('libdir') / 'java/dex/android_translation_layer',
                command: [d8_jar, join_paths(builddir_base, 'api-impl.jar'), hax_jar.full_path()])

  # gstub.jar
  subdir('src/gstub')

  custom_target('gstub.jar', build_by_default: true, input: [gstub_jar], output: ['gstub.jar'],
                install: true,
                install_dir : get_option('libdir') / 'java/dex/android_translation_layer',
                command: [d8_jar, join_paths(builddir_base, 'gstub.jar'), gstub_jar.full_path()])

  # ghax.jar
  subdir('src/ghax')

  custom_target('ghax.jar', build_by_default: true, input: [ghax_jar], output: ['ghax.jar'],
                install: true,
                install_dir : get_option('libdir') / 'java/dex/android_translation_layer',
                command: [d8_jar, join_paths(builddir_base, 'ghax.jar'), ghax_jar.full_path()])

  # test-runner.jar
  subdir('src/test-runner')

  custom_target('test_runner.jar', build_by_default: false, input: [test_runner_jar], output: ['test_runner.jar'],
                install: true,
                install_dir : get_option('libdir') / 'java/dex/android_translation_layer',
                command: [d8_jar, join_paths(builddir_base, 'test_runner.jar'), test_runner_jar.full_path()])

  #framework-res.apk
  subdir('res/framework-res')

  install_data([
               	'res/fonts.xml'
               ],
               install_dir: join_paths(get_option('prefix'), get_option('datadir')) + '/atl/system/etc')
endif
