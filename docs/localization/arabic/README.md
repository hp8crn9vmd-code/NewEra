# Arabic localization draft

NewEra currently ships its phone and car interfaces in English. This folder preserves the Arabic work from commit `a5aabb6` for a future localization pass. Gradle does not package files from this folder.

- [Workflow strings](res/values-ar/strings_workflows.xml) cover connection, setup, Drive Reserve, ad help and the Android Desktop controls.
- [Close confirmations](res/values-ar/strings_desktop_close.xml) cover closing apps in the shared car window.
- [Android locale configuration](res/xml/locales_config.xml), [previous locale code](AppLocale.kt.txt) and [activation changes](activation.patch) record the app language picker, RTL support and back arrow mirroring. The picker used `<string name="lang_ar" translatable="false">العربية</string>` in the default resources.
- [Lint configuration](lint.xml) records the Arabic-only gaps in older settings during that draft.

When resuming this work, review the current English strings against the preserved Arabic XML and adapt the locale and picker code to the current settings. Include Arabic in the APK locale filters when enabling it. Review RTL on the phone and on the car display, including narrow layouts, rotary navigation, numbers, mixed text and the fixed-position car dock.
