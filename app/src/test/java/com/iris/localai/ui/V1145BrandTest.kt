package com.iris.localai.ui

import com.iris.localai.ui.settings.SettingsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 二次开发版：应用名为「小海兔AI」，启动屏不再带 IRIDIS 字标。 */
class V1145BrandTest {
    private fun res(p: String) = listOf(File("src/main/res/$p"), File("app/src/main/res/$p")).first { it.exists() }.readText()

    @Test fun appNameIsXiaoHaiTuAi() = assertTrue(res("values/strings.xml").contains("<string name=\"app_name\" translatable=\"false\">小海兔AI</string>"))

    @Test fun versionLineUsesNewName() = assertEquals("小海兔AI 1.14.5-full", SettingsText.versionLine("1.14.5-full"))

    @Test fun splashHasNoLegacyWordmark() {
        for (d in listOf("values", "values-night")) assertTrue(!res("$d/themes.xml").contains("windowSplashScreenBrandingImage"))
    }
}
