# SPDX-License-Identifier: MIT
project('android_translation_layer', 'c',
  meson_version: '>= 1.8',
  # The gtk build's .so uses symbols only the gtk executable defines (it links with -rdynamic);
  # host=cli asks for a full link of its .so itself.
  default_options: ['b_lundef=false'],
)

cc = meson.get_compiler('c')
gnome = import('gnome')
dir_base = meson.current_source_dir()

host = get_option('host')
loop = get_option('loop')
ui = get_option('ui')
gfx = get_option('gfx')
device = get_option('device')
system = get_option('system')
shell = get_option('shell')
media = get_option('media')
test_hooks = get_option('test_hooks')

apple = host_machine.system() in ['darwin', 'ios']

foreach rule, broken : {
  'gfx=gsk goes with ui=gtk and only with it': (gfx == 'gsk') != (ui == 'gtk'),
  'gfx=coregraphics goes with ui=uikit and only with it': (gfx == 'coregraphics') != (ui == 'uikit'),
  'host=gtk goes with ui=gtk and only with it': (host == 'gtk') != (ui == 'gtk'),
  'loop=cfrunloop goes with an Apple host and only with it': (loop == 'cfrunloop') != apple,
  # the glib loop calls libandroid's ALooper_*, which only ui=gtk builds
  'loop=glib goes with ui=gtk and only with it': (loop == 'glib') != (ui == 'gtk'),
  'host=cli needs ui=headless': host == 'cli' and ui != 'headless',
  'ui=uikit needs an Apple host': ui == 'uikit' and not apple,
  'an Apple host needs host=embedded': apple and host != 'embedded',
}
  if broken
    error(rule)
  endif
endforeach
foreach slot, backend : {'device': device, 'system': system, 'shell': shell, 'media': media}
  if (backend == 'desktop-linux' and ui != 'gtk') or (backend == 'ios' and ui != 'uikit')
    error(f'@slot@=@backend@ needs ui=' + (backend == 'ios' ? 'uikit' : 'gtk'))
  endif
endforeach

# host: the process modes it supports, the default first
process_modes = {
  'gtk': ['per-process'], # today; :=general-todo::ATL-479=: adds one-process
  'cli': ['per-process', 'one-process'],
  'embedded': ['one-process'],
}[host]
process_mode = get_option('process_mode')
if process_mode == 'auto'
  process_mode = process_modes[0]
elif process_mode not in process_modes
  error(f'host=@host@ has no process_mode=@process_mode@, only ' + ' and '.join(process_modes))
endif

languages = ['c']
if ui == 'uikit'
  add_languages('objc', native: false)
  languages += 'objc'
  add_project_arguments('-fobjc-arc', language: 'objc')
endif
if test_hooks
  add_project_arguments('-DATL_TEST_HOOKS', language: languages)
endif

add_project_arguments('-DATL_ONE_PROCESS=' + (process_mode == 'one-process' ? '1' : '0'), language: languages)

threads = dependency('threads')
libm = cc.find_library('m', required: false)

if apple
  # jni.h and ART's headers come from the cross file's -I; Dine links ICU and the SDK's sqlite3.
  art = declare_dependency()
  jni = declare_dependency()
  sqlite = declare_dependency()
  icu = []
else
  art = dependency('art-standalone')
  art_libdir = art.get_variable(pkgconfig: 'libdir')
  # meson's jni dependency finds the JDK through the Java compiler
  add_languages('java', native: false)
  jni = dependency('jni')
  sqlite = dependency('sqlite3')
  icu = [dependency('icu-i18n'), dependency('icu-uc')]
endif
art_headers = art.partial_dependency(compile_args: true, includes: true)

if ui == 'gtk'
  # gtk4's own: the gsk backend hands graphene values to GSK.
  graphene = dependency('graphene-1.0')
  gtk = dependency('gtk4', version: '>= 4.22')
  glib = dependency('glib-2.0')
  gio = dependency('gio-2.0')
  libportal = dependency('libportal')
else
  # The subproject itself, not dependency(): a graphene-1.0.pc an earlier iOS install left in the
  # prefix would win.
  graphene = subproject('graphene', default_options: [
    'default_library=static',
    'gobject_types=false',
    'introspection=disabled',
    'tests=false',
    'installed_tests=false',
  ]).get_variable('graphene_dep')
endif

jni_calls_rt = include_directories('src/jni_calls')
prefix = get_option('prefix')
dex_dir = get_option('libdir') / 'java/dex/android_translation_layer'
natives_dir = dex_dir / 'natives'
art_rpath = prefix / get_option('libdir') / 'art'

jni_calls_dir = get_option('jni_calls_dir')
if meson.is_cross_build() and jni_calls_dir == ''
  error('a cross build takes jni_calls.h and jni_calls.c from a native build: set jni_calls_dir')
endif
if jni_calls_dir != ''
  jni_calls_c = files(jni_calls_dir / 'jni_calls.c')
  jni_generated = declare_dependency(
    include_directories: [include_directories(jni_calls_dir), jni_calls_rt])
else
  java_lib = art_libdir / 'java'
  core_jar = java_lib / 'core-all_classes.jar'
  java_jar = [
    find_program('build-aux/java_jar.py'),
    '--javac', find_program('javac').full_path(),
    '--boot-class-path', ':'.join([
      core_jar,
      java_lib / 'core-junit_classes.jar',
      java_lib / 'junit-runner_classes.jar',
    ]),
  ]
  jni_headers = dir_base / 'src/api-impl-jni/generated_headers'

  subdir('res/framework-res')  # framework_java, which src/api-impl compiles
  subdir('src/api-impl')  # hax_jar, which the three after it build against
  subdir('src/gstub')
  subdir('src/ghax')
  subdir('src/test-runner')

  jni_calls = custom_target('jni_calls',
    # the list's members are resolved in both jars
    input: ['src/jni_calls/jni_calls.list', hax_jar, core_jar],
    output: ['jni_calls.h', 'jni_calls.c'],
    command: [find_program('build-aux/jni_calls.py'), '--list', '@INPUT0@',
      '--header', '@OUTPUT0@', '--source', '@OUTPUT1@', '@INPUT1@', '@INPUT2@'],
    install: true,
    install_dir: get_option('includedir') / 'atl',
  )
  jni_calls_c = jni_calls[1]
  # hax_jar writes the JNI headers into the source tree, so a compile that includes them waits for it.
  jni_generated = declare_dependency(sources: [hax_jar, jni_calls[0]],
    include_directories: jni_calls_rt)

  d8_jar = find_program('build-aux/d8-jar.sh')
  foreach name, classes : {
    'api-impl.jar': hax_jar,
    'gstub.jar': gstub_jar,
    'ghax.jar': ghax_jar,
    'test_runner.jar': test_runner_jar,
  }
    custom_target(name,
      input: classes,
      output: name,
      command: [d8_jar, '@OUTPUT@', '@INPUT@'],
      # build-linux-stack.sh builds the test runner by name; install skips it until then
      build_by_default: name != 'test_runner.jar',
      install: true,
      install_dir: dex_dir,
    )
  endforeach

  install_data('res/fonts.xml', install_dir: get_option('datadir') / 'atl/system/etc')
endif

shared_sources = files(
  'src/api-impl-jni/android_atl_ATLInstaller.c',
  'src/api-impl-jni/android_atl_ATLPaths.c',
  'src/api-impl-jni/android_content_res_AssetManager.c',
  'src/api-impl-jni/android_os_MessageQueue.c',
  'src/api-impl-jni/android_os_SystemClock.c',
  'src/api-impl-jni/android_util_Log.c',
  'src/api-impl-jni/content/android_content_res_StringBlock.c',
  'src/api-impl-jni/content/android_content_res_XmlBlock.c',
  'src/api-impl-jni/database/android_database_SQLiteCommon.c',
  'src/api-impl-jni/database/android_database_SQLiteConnection.c',
  'src/api-impl-jni/database/android_database_SQLiteGlobal.c',
  'src/api-impl-jni/os/android_os_Process.c',
  'src/api-impl-jni/util.c',
  'src/jni_calls/jni_calls_rt.c',
  'src/shared/access_service.c',
  'src/shared/activity.c',
  'src/shared/alert.c',
  'src/shared/android_app_Dialog.c',
  'src/shared/android_app_WallpaperManager.c',
  'src/shared/android_atl_ATLAudioFocus.c',
  'src/shared/android_atl_ATLCanvas.c',
  'src/shared/android_atl_ATLClipboard.c',
  'src/shared/android_atl_ATLKeystore.c',
  'src/shared/android_atl_ATLMediaCodec.c',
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
  'src/shared/android_graphics_Path_curves.c',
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
  'src/shared/android_media_MediaExtractor.c',
  'src/shared/android_media_MediaMetadataRetriever.c',
  'src/shared/android_media_MediaPlayer.c',
  'src/shared/android_media_SoundPool.c',
  'src/shared/android_net_ConnectivityManager.c',
  'src/shared/android_opengl_GLES20.c',
  'src/shared/android_os_SystemVibrator.c',
  'src/shared/android_speech_tts_TextToSpeech.c',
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
  'src/shared/app.c',
  'src/shared/app_end.c',
  'src/shared/bitmap.c',
  'src/shared/clipboard_service.c',
  'src/shared/connectivity_service.c',
  'src/shared/device_delivery.c',
  'src/shared/failure.c',
  'src/shared/failure_exception.c',
  'src/shared/fd_path.c',
  'src/shared/input.c',
  'src/shared/insets.c',
  'src/shared/location_service.c',
  'src/shared/media_clock.c',
  'src/shared/media_focus.c',
  'src/shared/media_player_service.c',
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
  'src/shared/speech_service.c',
  'src/shared/startup.c',
  'src/shared/text.c',
  'src/shared/thread_names.c',
  'src/shared/upcall.c',
  'src/shared/utf8.c',
  'src/shared/vibrator_service.c',
  'src/shared/watchdog.c',
  'src/shared/windows.c',
)
if test_hooks
  shared_sources += files(
    'src/shared/android_atl_ATLTestHooks.c',
    'src/shared/device_hooks.c',
    'src/shared/media_hooks.c',
    'src/shared/shell_hooks.c',
    'src/shared/system_hooks.c',
    'src/shared/test_ends.c',
    'src/shared/test_fail.c',
    'src/shared/test_hooks.c',
  )
endif

# off64_t: ART's androidfw_c_api.h and the NDK's android/asset_manager.h
shared_args = ['-D_LARGEFILE64_SOURCE']
if ui == 'gtk'
  shared_args += '-DATL_LIBANDROID'
endif

# No gtk or glib here: the iOS build has neither.
atl_shared = static_library('atl_shared', shared_sources, jni_calls_c,
  c_args: shared_args,
  dependencies: [art_headers, graphene, icu, jni, sqlite, jni_generated],
)

if ui == 'gtk'
  libandroid = shared_library('android',
    files(
      'src/libandroid/asset_manager.c',
      'src/libandroid/bitmap.c',
      'src/libandroid/configuration.c',
      'src/libandroid/egl.c',
      'src/libandroid/input.c',
      'src/libandroid/looper.c',
      'src/libandroid/media.c',
      'src/libandroid/native_activity.c',
      'src/libandroid/native_window.c',
      'src/libandroid/sensor.c',
      'src/libandroid/trace.c',
    ),
    # the NDK headers in ART's include dir mark each function with __INTRODUCED_IN
    c_args: ['-D_LARGEFILE64_SOURCE', '-D__INTRODUCED_IN(api)='],
    link_args: ['-Wl,-z,lazy'],
    dependencies: [
      art_headers, gtk, jni, jni_generated,
      dependency('openxr').partial_dependency(compile_args: true, includes: true),
      dependency('vulkan'),
    ],
    soversion: '0',
    install: true,
  )
endif

backends = {}

if device == 'desktop-linux'
  backends += {'device': [files(
    'src/backends/device/desktop-linux/access.c',
    'src/backends/device/desktop-linux/connectivity.c',
    'src/backends/device/desktop-linux/location.c',
    'src/backends/device/desktop-linux/sensors.c',
    'src/backends/device/desktop-linux/vibrator.c',
  ), [gio, glib, graphene, dependency('gudev-1.0'), libportal]]}
elif device == 'ios'
  backends += {'device': [files(
    'src/backends/device/ios/access.m',
    'src/backends/device/ios/connectivity.m',
    'src/backends/device/ios/location.m',
    'src/backends/device/ios/sensors.m',
    'src/backends/device/ios/vibrator.m',
  ), []]}
else
  backends += {'device': [files(
    'src/backends/device/none/access.c',
    'src/backends/device/none/connectivity.c',
    'src/backends/device/none/location.c',
    'src/backends/device/none/sensors.c',
    'src/backends/device/none/vibrator.c',
  ), []]}
endif

if gfx == 'coregraphics'
  backends += {'gfx': [files(
    'src/backends/gfx/coregraphics/bitmap.c',
    'src/backends/gfx/coregraphics/draw.c',
    'src/backends/gfx/coregraphics/painter.c',
    'src/backends/gfx/coregraphics/text.c',
    'src/backends/gfx/record/canvas.c',
    'src/backends/gfx/record/paint.c',
  ), [graphene]]}
elif gfx == 'gsk'
  backends += {'gfx': [files(
    'src/backends/gfx/cairo/painter.c',
    'src/backends/gfx/gsk/bitmap.c',
    'src/backends/gfx/gsk/canvas.c',
    'src/backends/gfx/gsk/container.c',
    'src/backends/gfx/gsk/ninepatch.c',
    'src/backends/gfx/gsk/paint.c',
    'src/backends/gfx/gsk/painter.c',
    'src/backends/gfx/gsk/path.c',
    'src/backends/gfx/gsk/text.c',
  ), [gtk, jni]]}
else
  backends += {'gfx': [files(
    'src/backends/gfx/cairo/painter.c',
    'src/backends/gfx/record/bitmap.c',
    'src/backends/gfx/record/canvas.c',
    'src/backends/gfx/record/paint.c',
    'src/backends/gfx/record/painter.c',
    'src/backends/gfx/record/text.c',
  ), [dependency('cairo'), graphene, dependency('libpng'), dependency('libwebp')]]}
endif

if host == 'cli'
  backends += {'host': [files('src/backends/host/cli/host.c'), [jni, threads]]}
elif host == 'embedded'
  backends += {'host': [files('src/backends/host/embedded/embedded.c'), [
    declare_dependency(include_directories: 'src/shared'), jni, art_headers,
  ]]}
else
  backends += {'host': [files(
    'src/backends/host/gtk/android_atl_GVariantBuilderParcel.c',
    'src/backends/host/gtk/android_atl_GVariantIterParcel.c',
    'src/backends/host/gtk/crash_window.c',
    'src/backends/host/gtk/host.c',
    'src/backends/host/gtk/intents.c',
  ), [gtk, jni, jni_generated]]}
endif

if loop == 'cfrunloop'
  backends += {'loop': [files('src/backends/loop/cfrunloop/loop.c'), []]}
elif loop == 'glib'
  backends += {'loop': [files('src/backends/loop/glib/loop.c'), [
    glib, declare_dependency(link_with: libandroid),
  ]]}
else
  backends += {'loop': [files('src/backends/loop/poll/loop.c'), [threads]]}
endif

if media == 'desktop-linux'
  speechd = dependency('speech-dispatcher')
  gst_app = dependency('gstreamer-app-1.0')
  libav = [
    dependency('libavcodec', version: '>= 59.24'),
    dependency('libavformat'),
    dependency('libavutil'),
    dependency('libswresample'),
  ]
  soup = dependency('libsoup-3.0')
  backends += {'media': [files(
    'src/backends/media/desktop-linux/codec.c',
    'src/backends/media/desktop-linux/extractor.c',
    'src/backends/media/desktop-linux/in.c',
    'src/backends/media/desktop-linux/out.c',
    'src/backends/media/desktop-linux/player.c',
    'src/backends/media/desktop-linux/sound.c',
    'src/backends/media/desktop-linux/speech.c',
    'src/backends/media/desktop-linux/stub.c',
    'src/backends/media/desktop-linux/volume.c',
    'src/shared/media_voices.c',
  ), [dependency('alsa'), gst_app, libav, libm, soup, speechd, threads]]}
elif media == 'ios'
  # sound.m and vorbis.c include stb_vorbis.c for its declarations only; this compiles its code
  backends += {'media': [files(
    'src/backends/media/ios/codec.m',
    'src/backends/media/ios/extractor.m',
    'src/backends/media/ios/in.m',
    'src/backends/media/ios/metadata.m',
    'src/backends/media/ios/out.m',
    'src/backends/media/ios/player.m',
    'src/backends/media/ios/session.m',
    'src/backends/media/ios/sound.m',
    'src/backends/media/ios/speech.m',
    'src/backends/media/ios/volume.m',
    'src/backends/media/ios/vorbis.c',
    'src/shared/media_voices.c',
  ), [subproject('stb').get_variable('stb_vorbis_dep')]]}
else
  backends += {'media': [files(
    'src/backends/media/none/codec.c',
    'src/backends/media/none/extractor.c',
    'src/backends/media/none/in.c',
    'src/backends/media/none/out.c',
    'src/backends/media/none/player.c',
    'src/backends/media/none/session.c',
    'src/backends/media/none/sound.c',
    'src/backends/media/none/speech.c',
  ), []]}
endif

if shell == 'desktop-linux'
  backends += {'shell': [files(
    'src/backends/shell/desktop-linux/mime.c',
    'src/backends/shell/desktop-linux/open.c',
    'src/backends/shell/desktop-linux/pick.c',
    'src/backends/shell/desktop-linux/share.c',
  ), [gtk, libportal]]}
elif shell == 'ios'
  backends += {'shell': [files(
    'src/backends/shell/ios/mime.m',
    'src/backends/shell/ios/open.m',
    'src/backends/shell/ios/pick.m',
    'src/backends/shell/ios/presenter.m',
    'src/backends/shell/ios/share.m',
  ), []]}
else
  backends += {'shell': [files('src/backends/shell/none/open.c'), []]}
endif

if system == 'desktop-linux'
  unifiedpush = []
  foreach role : ['Distributor', 'Connector']
    unifiedpush += gnome.gdbus_codegen('unifiedpush-' + role.to_lower(),
      sources: f'src/backends/system/desktop-linux/org.unifiedpush.@role@1.xml',
      interface_prefix: 'org.unifiedpush',
    )
  endforeach
  backends += {'system': [files(
    'src/backends/system/desktop-linux/clipboard.c',
    'src/backends/system/desktop-linux/keystore.c',
    'src/backends/system/desktop-linux/push.c',
    'src/backends/system/desktop-linux/wallpaper.c',
  ) + unifiedpush, [gtk, libportal, dependency('libsecret-1')]]}
elif system == 'ios'
  backends += {'system': [files(
    'src/backends/system/ios/clipboard.m',
    'src/backends/system/ios/keystore.m',
    'src/backends/system/ios/push.c',
    'src/backends/system/ios/wallpaper.c',
  ), []]}
else
  backends += {'system': [files(
    'src/backends/system/none/clipboard.c',
    'src/backends/system/none/keystore.c',
    'src/backends/system/none/push.c',
    'src/backends/system/none/wallpaper.c',
  ), []]}
endif

if ui == 'gtk'
  ui_sources = files(
    'src/api-impl-jni/views/AndroidLayout.c',
    'src/backends/ui/gtk/dialog.c',
    'src/backends/ui/gtk/display.c',
    'src/backends/ui/gtk/edit.c',
    'src/backends/ui/gtk/input.c',
    'src/backends/ui/gtk/menu.c',
    'src/backends/ui/gtk/text.c',
    'src/backends/ui/gtk/title_bar.c',
    'src/backends/ui/gtk/toast.c',
    'src/backends/ui/gtk/view.c',
    'src/backends/ui/gtk/widgets.c',
    'src/backends/ui/gtk/window.c',
  )
  if test_hooks
    ui_sources += files('src/backends/ui/gtk/agent.c', 'src/backends/ui/gtk/dump.c')
  endif
  backends += {'ui': [ui_sources, [gtk, jni, libportal, jni_generated]]}
else
  if ui == 'headless'
    ui_sources = files(
      'src/backends/ui/headless/dialog.c',
      'src/backends/ui/headless/edit.c',
      'src/backends/ui/headless/input.c',
      'src/backends/ui/headless/menu.c',
      'src/backends/ui/headless/toast.c',
      'src/backends/ui/headless/views.c',
      'src/backends/ui/records/ui.c',
    )
  else
    ui_sources = files(
      'src/backends/ui/records/ui.c',
      'src/backends/ui/uikit/dialog.m',
      'src/backends/ui/uikit/input.m',
      'src/backends/ui/uikit/keys.m',
      'src/backends/ui/uikit/menu.m',
      'src/backends/ui/uikit/panel.m',
      'src/backends/ui/uikit/toast.m',
      'src/backends/ui/uikit/view.m',
    )
  endif
  if test_hooks
    ui_sources += files('src/backends/ui/records/dump.c')
  endif
  backends += {'ui': [ui_sources, []]}
endif

# Every none backend logs through it; once in the product, or the link sees it twice.
if 'none' in [device, system, shell, media]
  backends += {'none_log': [files('src/backends/none_log.c'), []]}
endif

product_parts = [atl_shared]
foreach part, sources_and_deps : backends
  product_parts += static_library('atl_' + part, sources_and_deps[0],
    dependencies: sources_and_deps[1],
  )
endforeach

if host == 'embedded'
  # Dine force-loads the archive: ART looks natives up by name, so every object stays.
  static_library('translation_layer_main',
    link_whole: product_parts,
    install: true,
  )
  embedded_headers = files('src/backends/host/embedded/atl_embedded.h', 'src/shared/nav.h', 'src/shared/failure.h')
  if ui == 'uikit'
    embedded_headers += files('src/backends/ui/uikit/surface.h')
  endif
  install_headers(embedded_headers, subdir: 'atl')
else
  main_sources = []
  main_args = []
  main_deps = [art, jni, sqlite]
  main_link_args = []
  if ui == 'gtk'
    subdir('protocol')
    main_sources += files(
      'src/api-impl-jni/AssetInputStream.c',
      'src/api-impl-jni/android_app_NativeActivity.c',
      'src/api-impl-jni/android_inputmethodservice_InputMethodService.c',
      'src/api-impl-jni/android_opengl_GLES10.c',
      'src/api-impl-jni/android_opengl_GLES20.c',
      'src/api-impl-jni/android_opengl_GLUtils.c',
      'src/api-impl-jni/android_os_MemoryFile.c',
      'src/api-impl-jni/android_view_Window.c',
      'src/api-impl-jni/app/android_app_NotificationManager.c',
      'src/api-impl-jni/com_google_android_gles_jni_GLImpl.c',
      'src/api-impl-jni/egl/android_opengl_EGL14.c',
      'src/api-impl-jni/egl/com_google_android_gles_jni_EGLImpl.c',
      'src/api-impl-jni/gl_data.c',
      'src/api-impl-jni/graphics/android_atl_ATLCanvas.c',
      'src/api-impl-jni/graphics/android_graphics_drawable_Drawable.c',
      'src/api-impl-jni/graphics/android_view_RenderNode.c',
      'src/api-impl-jni/gtk_util.c',
      'src/api-impl-jni/media/android_media_MediaCodec.c',
      'src/api-impl-jni/media/android_media_session_MediaSession.c',
      'src/api-impl-jni/media/codec_data.c',
      'src/api-impl-jni/views/android_view_View.c',
      'src/api-impl-jni/views/android_view_inputmethod_InputMethodManager.c',
      'src/api-impl-jni/widgets/WrapperWidget.c',
      'src/api-impl-jni/widgets/android_view_SurfaceView.c',
      'src/api-impl-jni/widgets/android_webkit_WebView.c',
      'src/api-impl-jni/widgets/android_widget_DatePicker.c',
      'src/api-impl-jni/widgets/android_widget_SeekBar.c',
      'src/api-impl-jni/widgets/android_widget_Spinner.c',
      'src/api-impl-jni/widgets/android_widget_TimePicker.c',
    )
    main_sources += wl_proto_sources
    mpris = gnome.gdbus_codegen('mpris-dbus',
      sources: 'src/api-impl-jni/media/org.mpris.MediaPlayer2.xml',
      interface_prefix: 'org.mpris',
    )
    main_sources += mpris
    main_args += '-D_LARGEFILE64_SOURCE'
    main_deps += [
      dependency('egl'),
      dependency('gio-unix-2.0'),
      dependency('gl'),
      gtk,
      dependency('libavcodec', version: '>= 59'),
      dependency('libdrm'),
      dependency('libswscale'),
      dependency('wayland-client'),
      dependency('webkitgtk-6.0'),
      jni_generated,
      declare_dependency(link_with: libandroid),
    ]
    layer_shell = dependency('gtk4-layer-shell-0', required: false)
    if layer_shell.found()
      main_sources += files('src/api-impl-jni/app/android_atl_ATLKeyboardDialog.c')
      main_args += '-DATL_HAS_OSK'
      main_deps = [layer_shell] + main_deps # its wrappers work only when linked before wayland-client
    endif
  else
    main_deps += [cc.find_library('log', dirs: art_libdir / 'art'), libm]
    main_link_args += '-Wl,--no-undefined'
  endif

  translation_layer_main = shared_library('translation_layer_main', main_sources,
    c_args: main_args,
    link_args: main_link_args,
    link_whole: product_parts,
    dependencies: main_deps,
    install: true,
    install_dir: natives_dir,
    install_rpath: '$ORIGIN/:' + art_rpath,
  )

  dl_bio = cc.find_library('dl_bio')
  if host == 'gtk'
    executable('android-translation-layer',
      files(
        'src/main-executable/actions.c',
        'src/main-executable/back_button.c',
        'src/main-executable/bionic_compat.c',
        'src/main-executable/libc_bio_path_overrides.c',
        'src/main-executable/main.c',
        'src/shared/host_linux.c',
      ),
      gnome.compile_resources('atl_resources', 'src/main-executable/atl.gresource.xml'),
      c_args: ['-DINSTALL_DATADIR="' + prefix / get_option('datadir') + '"'],
      # the .so takes back_button_set_sensitive, host_app and window from here
      link_args: ['-rdynamic'],
      link_with: translation_layer_main,
      dependencies: [
        art, cc.find_library('c_bio'), dependency('dl'), dl_bio, dependency('fontconfig'), gtk,
        jni, libportal, jni_generated,
      ],
      install: true,
      install_rpath: art_rpath + ':' + prefix / natives_dir,
    )
  else
    executable('android-translation-layer',
      files(
        'src/backends/host/cli/main.c',
        'src/main-executable/bionic_compat.c',
        'src/shared/host_linux.c',
      ),
      link_with: translation_layer_main,
      dependencies: [art, dl_bio, jni, jni_generated],
      install: true,
      install_rpath: art_rpath + ':' + prefix / natives_dir,
    )
  endif
endif

# A row's -U or -D of ATL_TEST_HOOKS comes after the project-wide define, so it wins whatever
# test_hooks is.

if not apple
  ndk_args = ['-D_LARGEFILE64_SOURCE', '-D__INTRODUCED_IN(api)=']
  no_hooks = '-UATL_TEST_HOOKS'
  hooks = '-DATL_TEST_HOOKS'
  none_log = 'src/backends/none_log.c'

  app_end_test = {
    'test': 'tests/shared/app_end_test.c',
    'with': ['src/shared/app_end.c', 'src/shared/android_atl_ATLAudioFocus.c', jni_calls_c, 'src/jni_calls/jni_calls_rt.c'],
    # shorter waits than a phone needs
    'args': [no_hooks, '-fsanitize=address', '-DTEXTS_MS=800', '-DGONE_MS=700', '-DHOOKS_MS=500', '-DCLEAN_UP_MS=300', '-DLOOK_MS=100'],
    'link_args': ['-fsanitize=address', '-Wl,--wrap=_exit'],
    'timeout': 90, # it waits out each of those, which takes most of its 20 s
    'deps': [art_headers, jni, jni_generated, threads],
  }
  queue_test = {
    'test': 'tests/loop/queue_test.c',
    'with': ['src/api-impl-jni/android_os_MessageQueue.c', jni_calls_c, 'src/jni_calls/jni_calls_rt.c'],
    'deps': [art_headers, jni, jni_generated, threads],
  }
  native_tests = {
    'queue': queue_test + {'args': ['-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=0']},
    'queue-one': queue_test + {'args': ['-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=1']},
    'app-end': app_end_test + {'args': app_end_test['args'] + ['-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=0']},
    'app-end-one': app_end_test + {'args': app_end_test['args'] + ['-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=1']},
    'watchdog': {
      'test': 'tests/shared/watchdog_test.c',
      'with': ['src/shared/watchdog.c', 'src/shared/thread_names.c', 'src/shared/android_atl_ATLClipboard.c', jni_calls_c, 'src/jni_calls/jni_calls_rt.c'],
      'args': [hooks, '-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=1'],
      'link_args': ['-Wl,--wrap=pthread_mutex_lock,--wrap=pthread_mutex_unlock,--wrap=pthread_cond_wait',
                    '-Wl,--wrap=pthread_cond_signal,--wrap=pthread_create'],
      'deps': [art_headers, jni, jni_generated, threads],
    },
    'device-access': {
      'test': 'tests/device/access_test.c',
      'with': ['src/shared/access_service.c'],
      'args': [no_hooks],
      'deps': [threads],
    },
    'device-connectivity': {
      'test': 'tests/device/connectivity_test.c',
      'with': ['src/shared/connectivity_service.c'],
      'deps': [threads],
    },
    'device-delivery': {
      'test': 'tests/device/delivery_test.c',
      'with': ['src/shared/device_delivery.c'],
      # finds locks taken in two orders without the deadlock
      'args': ['-fsanitize=thread'],
      'link_args': ['-fsanitize=thread'],
      'deps': [jni, threads],
    },
    'device-hooks': {
      'test': 'tests/device/hooks_test.c',
      'with': ['src/shared/device_hooks.c'],
      'args': [hooks],
      'deps': [threads],
    },
    'device-location': {
      'test': 'tests/device/location_test.c',
      'with': ['src/shared/location_service.c'],
      'args': [no_hooks],
      'deps': [threads, libm],
    },
    'device-none': {
      'test': 'tests/device/none_test.c',
      'with': [
        none_log,
        'src/backends/device/none/access.c',
        'src/backends/device/none/connectivity.c',
        'src/backends/device/none/location.c',
        'src/backends/device/none/sensors.c',
        'src/backends/device/none/vibrator.c',
      ],
    },
    'device-sensors': {
      'test': 'tests/device/sensors_test.c',
      'with': ['src/shared/sensor_service.c'],
      'args': [no_hooks],
      'deps': [threads],
    },
    'device-vibrator': {
      'test': 'tests/device/vibrator_test.c',
      'with': ['src/shared/vibrator_service.c'],
      'args': [no_hooks, '-DDEVICE_VIBRATOR_ON_MAX_MS=1000'],
      'deps': [threads],
    },
    'failure': {
      'test': 'tests/shared/failure_test.c',
      'with': ['src/shared/failure.c', 'src/shared/utf8.c'],
      'args': ['-fsanitize=address,undefined'],
      'link_args': ['-fsanitize=address,undefined'],
      'deps': [jni, threads],
    },
    'libandroid-configuration': {
      'test': 'tests/libandroid/configuration_test.c',
      'with': ['src/libandroid/configuration.c'],
      'args': ndk_args,
      'deps': [cc.find_library('androidfw', dirs: art_libdir / 'art'), art_headers],
    },
    'libandroid-sensor': {
      'test': 'tests/libandroid/sensor_test.c',
      'with': ['src/libandroid/sensor.c', 'src/shared/sensor_service.c'],
      'args': ndk_args + [no_hooks],
      'deps': [art_headers, jni, threads],
    },
    'libandroid-trace': {
      'test': 'tests/libandroid/trace_test.c',
      'with': ['src/libandroid/trace.c'],
      'args': ndk_args,
      'deps': [art_headers],
    },
    'media-focus': {
      'test': 'tests/media/focus_test.c',
      'with': ['src/shared/media_focus.c'],
      'deps': [threads],
    },
    'media-hooks': {
      'test': 'tests/media/hooks_test.c',
      'with': ['src/shared/media_hooks.c', 'src/shared/media_clock.c'],
      'args': [hooks],
      'deps': [threads],
    },
    'media-none': {
      'test': 'tests/media/none_test.c',
      'with': [
        none_log,
        'src/shared/media_clock.c',
        'src/backends/media/none/codec.c',
        'src/backends/media/none/extractor.c',
        'src/backends/media/none/in.c',
        'src/backends/media/none/out.c',
        'src/backends/media/none/player.c',
        'src/backends/media/none/session.c',
        'src/backends/media/none/sound.c',
        'src/backends/media/none/speech.c',
      ],
      'deps': [threads],
    },
    'media-player-service': {
      'test': 'tests/media/player_service_test.c',
      'with': ['src/shared/media_player_service.c'],
      'args': [no_hooks, '-fsanitize=address'],
      'link_args': ['-fsanitize=address'],
      'deps': [threads],
    },
    'media-service': {
      'test': 'tests/media/service_test.c',
      'with': ['src/shared/media_service.c', 'src/shared/media_clock.c'],
      'args': [no_hooks, '-fsanitize=address'],
      'link_args': ['-fsanitize=address', '-Wl,--wrap=pthread_mutex_unlock'],
      'deps': [threads],
    },
    'media-speech': {
      'test': 'tests/media/speech_test.c',
      'with': ['src/shared/speech_service.c'],
      'args': [no_hooks],
      'deps': [threads],
    },
    'media-voices': {
      'test': 'tests/media/voices_test.c',
      'with': ['src/shared/media_voices.c'],
      'deps': [libm],
    },
    'pointers': {
      'test': 'tests/loop/pointers_test.c',
      'with': ['src/shared/pointers.c'],
    },
    'ninepatch': {
      'test': 'tests/shared/ninepatch_test.c',
      'with': ['src/shared/ninepatch.c'],
      'args': ['-fsanitize=address,undefined'],
      'link_args': ['-fsanitize=address,undefined'],
      'deps': [libm],
    },
    'path': {
      'test': 'tests/shared/path_test.c',
      'with': ['src/shared/path.c', 'src/shared/region.c'],
      'deps': [graphene, libm],
    },
    'shell-fd-path': {
      'test': 'tests/shell/fd_path_test.c',
      'with': ['src/shared/fd_path.c'],
    },
    'shell-hooks': {
      'test': 'tests/shell/hooks_test.c',
      'with': ['src/shared/shell_hooks.c'],
      'args': [hooks],
      'deps': [threads],
    },
    'shell-none': {
      'test': 'tests/shell/none_test.c',
      'with': [none_log, 'src/backends/shell/none/open.c'],
    },
    'shell-picked-files': {
      'test': 'tests/shell/picked_files_test.c',
      'with': ['src/shared/picked_files.c'],
      'args': [no_hooks, '-UATL_ONE_PROCESS', '-DATL_ONE_PROCESS=0'],
      'deps': [threads],
    },
    'system-hooks': {
      'test': 'tests/system/hooks_test.c',
      'with': ['src/shared/system_hooks.c'],
      'args': [hooks],
      'deps': [threads],
    },
    'system-none': {
      'test': 'tests/system/none_test.c',
      'with': [
        none_log,
        'src/backends/system/none/clipboard.c',
        'src/backends/system/none/keystore.c',
        'src/backends/system/none/push.c',
        'src/backends/system/none/wallpaper.c',
      ],
      'deps': [threads],
    },
    'system-clipboard': {
      'test': 'tests/system/clipboard_test.c',
      'with': ['src/shared/clipboard_service.c'],
      'args': [no_hooks],
      'deps': [threads],
    },
    'system-push': {
      'test': 'tests/system/push_test.c',
      'with': ['src/shared/push_service.c'],
      'deps': [threads],
    },
    'ui-records': {
      'test': 'tests/ui/records_test.c',
      'with': ['src/backends/ui/records/ui.c', 'src/shared/pointers.c'],
      'args': [no_hooks],
      'deps': [jni, threads],
    },
  }

  if loop == 'glib'
    native_tests += {'loop': {
      'test': 'tests/loop/loop_test.c',
      'with': ['src/backends/loop/glib/loop.c'],
      'args': ['-DLOOP_GLIB'],
      'deps': [glib],
    }}
    native_tests += {'libandroid-looper': {
      'test': 'tests/libandroid/looper_test.c',
      'with': ['src/libandroid/looper.c', 'src/backends/loop/glib/loop.c'],
      'args': ndk_args,
      'deps': [art_headers, glib, threads],
    }}
  elif loop == 'poll'
    native_tests += {'loop': {
      'test': 'tests/loop/loop_test.c',
      'with': ['src/backends/loop/poll/loop.c'],
      'deps': [threads],
    }}
  endif

  if device == 'desktop-linux'
    native_tests += {
      'device-desktop-access': {
        'test': 'tests/device/desktop_access_test.c',
        'with': ['src/backends/device/desktop-linux/access.c'],
      },
      'device-desktop-vibrator': {
        'test': 'tests/device/desktop_vibrator_test.c',
        'with': ['src/backends/device/desktop-linux/vibrator.c'],
        'link_args': ['-Wl,--wrap=open,--wrap=open64,--wrap=close,--wrap=ioctl,--wrap=write'],
        'deps': [dependency('gudev-1.0')],
      },
      'device-iio': {
        'test': 'tests/device/iio_test.c',
        'with': ['src/backends/device/desktop-linux/sensors.c'],
        # the test builds a fake sysfs tree there
        'args': ['-DIIO_DEVICES="' + meson.current_build_dir() / 'iio-test' + '"'],
        'deps': [glib, threads],
      },
      'device-portal': {
        'test': 'tests/device/portal_test.c',
        'with': ['src/backends/device/desktop-linux/location.c'],
        'deps': [gio, libportal, threads],
        'bus': 'tests/device/portal-bus.conf',
      },
    }
  endif

  if media == 'desktop-linux'
    native_tests += {
      'media-desktop-codec': {
        'test': 'tests/media/desktop_codec_test.c',
        'with': ['src/backends/media/desktop-linux/codec.c'],
        'args': [
          '-DRAW="' + meson.current_source_dir() / 'tests/interpreter/apks/media/res/raw' + '"',
          '-fsanitize=address',
        ],
        'link_args': ['-fsanitize=address'],
        'deps': [libav, libm, threads],
      },
      'media-desktop-extractor': {
        'test': 'tests/media/desktop_extractor_test.c',
        'with': ['src/backends/media/desktop-linux/extractor.c'],
        'args': [
          '-DRAW="' + meson.current_source_dir() / 'tests/interpreter/apks/media/res/raw' + '"',
          '-fsanitize=address',
        ],
        'link_args': ['-fsanitize=address'],
        'deps': [libav, libm, threads],
      },
      'media-desktop-player': {
        'test': 'tests/media/desktop_player_test.c',
        'with': ['src/backends/media/desktop-linux/player.c', 'src/shared/media_clock.c'],
        'args': [
          '-DREMOTE_STALL_MS=8000',
          '-DSTALL_MS=3500',
          '-DRAW="' + meson.current_source_dir() / 'tests/interpreter/apks/media/res/raw' + '"',
        ],
        'deps': [gst_app, libm, soup, threads],
        'timeout': 120,
      },
      'media-desktop-sound': {
        'test': 'tests/media/desktop_sound_test.c',
        'with': ['src/backends/media/desktop-linux/sound.c', 'src/shared/media_voices.c'],
        'args': [
          '-DDECODE_STALL_MS=500',
          '-DSOUND_IDLE_MS=300',
          '-DBLIP_OGG="' + meson.current_source_dir() / 'tests/interpreter/apks/media/res/raw/blip_ogg.ogg' + '"',
        ],
        'deps': [gst_app, libm, threads],
      },
      'media-desktop-speech': {
        'test': 'tests/media/desktop_speech_test.c',
        'with': ['src/backends/media/desktop-linux/speech.c'],
        'args': ['-DSPEECH_OPEN_MS=1500'],
        'deps': [libm, speechd, threads],
      },
    }
  endif

  if ui == 'gtk'
    native_tests += {
      'asset-input-stream': {
        'test': 'tests/shared/asset_input_stream_test.c',
        'with': ['src/api-impl-jni/AssetInputStream.c'],
        'args': shared_args,
        'deps': [art_headers, gio],
      },
      'gfx-gsk-ninepatch': {
        'test': 'tests/gfx/ninepatch_test.c',
        'with': ['src/backends/gfx/gsk/ninepatch.c', 'src/shared/ninepatch.c'],
        'deps': [gtk, libm, threads],
      },
      'ui-color-scheme': {
        'test': 'tests/ui/color_scheme_test.c',
        'with': ['src/backends/ui/gtk/display.c', 'src/backends/ui/gtk/title_bar.c'],
        'deps': [gtk, jni, libm, threads],
        'bus': 'tests/device/portal-bus.conf',
      },
      'ui-crash-window': {
        'test': 'tests/ui/crash_window_test.c',
        'with': ['src/backends/host/gtk/crash_window.c', 'src/shared/failure.c', 'src/shared/utf8.c'],
        'args': [no_hooks, '-DAPP_END_MS=60000'],
        'deps': [gtk, jni, threads],
      },
      'ui-redraw': {
        'test': 'tests/ui/redraw_test.c',
        'with': [
          'src/api-impl-jni/gtk_util.c',
          'src/api-impl-jni/views/AndroidLayout.c',
          'src/api-impl-jni/widgets/WrapperWidget.c',
          'src/backends/ui/gtk/view.c',
        ],
        'deps': [art_headers, gtk, jni, jni_generated],
        # a compositor sends no frames to a window that another test's covers
        'parallel': false,
      },
      'ui-title-bar': {
        'test': 'tests/ui/title_bar_test.c',
        'with': ['src/backends/ui/gtk/title_bar.c'],
        'deps': [gtk, libm],
      },
      'media-codec-data': {
        'test': 'tests/media/codec_data_test.c',
        'with': ['src/api-impl-jni/media/codec_data.c'],
        'args': ['-fsanitize=address'],
        'link_args': ['-fsanitize=address'],
      },
      'media-mpris': {
        'test': 'tests/media/mpris_test.c',
        'with': ['src/api-impl-jni/media/android_media_session_MediaSession.c', mpris],
        'deps': [dependency('gio-unix-2.0'), jni, jni_generated, threads],
        'bus': 'tests/device/portal-bus.conf',
      },
      'libandroid-egl': {
        'test': 'tests/libandroid/egl_test.c',
        'with': ['src/libandroid/egl.c'],
        'deps': [dependency('egl'), dependency('gl'), dependency('wayland-client'), dependency('wayland-egl'), gtk, jni, threads],
      },
      'libandroid-input': {
        'test': 'tests/libandroid/input_test.c',
        'with': ['src/libandroid/input.c'],
        'args': ndk_args,
        'deps': [art_headers, gtk, jni, jni_generated],
      },
      'libandroid-native-window': {
        'test': 'tests/libandroid/native_window_test.c',
        'with': ['src/libandroid/native_window.c'],
        'deps': [
          dependency('egl'), dependency('gl'), dependency('wayland-client'), dependency('wayland-egl'),
          gtk, jni, jni_generated, threads,
          dependency('openxr').partial_dependency(compile_args: true, includes: true),
          dependency('vulkan'), dependency('x11'),
        ],
      },
    }

    # the interpreter suite's desktop for the settings:notifications row
    executable('fake_notifications', 'tests/interpreter/desktop/fake_notifications.c', dependencies: gio)
  endif

  foreach name, row : native_tests
    exe = executable(name.underscorify() + '_test', row['test'], row['with'],
      c_args: row.get('args', []),
      link_args: row.get('link_args', []),
      dependencies: row.get('deps', []),
    )
    if 'bus' in row
      test(name, find_program('dbus-run-session'),
        args: ['--config-file', files(row['bus']), '--', exe])
    else
      test(name, exe, timeout: row.get('timeout', 30), is_parallel: row.get('parallel', true))
    endif
  endforeach
endif
