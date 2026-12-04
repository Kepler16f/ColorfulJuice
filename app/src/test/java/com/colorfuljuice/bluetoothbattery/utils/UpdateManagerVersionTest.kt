package com.colorfuljuice.bluetoothbattery.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [UpdateManager.compareVersions] 的单元测试。
 *
 * 这个函数决定"要不要提示用户更新",一旦判错就是两种失败:
 * 把新版当成旧版(用户拿不到修复),或者把旧版当成新版(用户被反复骚扰)。
 * 它是纯函数,不需要 Android 环境,最适合用单测锁住语义。
 */
class UpdateManagerVersionTest {

    @Test
    fun `相同版本号应相等`() {
        assertEquals(0, UpdateManager.compareVersions("0.1.4", "0.1.4"))
        assertEquals(0, UpdateManager.compareVersions("v0.1.4", "0.1.4"))
        assertEquals(0, UpdateManager.compareVersions("0.1.4", "V0.1.4"))
    }

    @Test
    fun `补丁号大的更新`() {
        assertTrue(UpdateManager.compareVersions("0.1.5", "0.1.4") > 0)
        assertTrue(UpdateManager.compareVersions("0.2.0", "0.1.9") > 0)
        assertTrue(UpdateManager.compareVersions("1.0.0", "0.9.9") > 0)
    }

    @Test
    fun `补丁号小的更旧`() {
        assertTrue(UpdateManager.compareVersions("0.1.3", "0.1.4") < 0)
        assertTrue(UpdateManager.compareVersions("0.1.9", "0.2.0") < 0)
    }

    @Test
    fun `dev 后缀版本比正式版旧`() {
        // 0.1.2 > 0.1.2_dev1 > 0.1.2_dev0
        assertTrue(UpdateManager.compareVersions("0.1.2", "0.1.2_dev1") > 0)
        assertTrue(UpdateManager.compareVersions("0.1.2_dev1", "0.1.2_dev0") > 0)
    }

    @Test
    fun `dev 后缀版本比同号正式版旧但比更早的正式版新`() {
        assertTrue(UpdateManager.compareVersions("0.1.3_dev1", "0.1.2") > 0)
        assertTrue(UpdateManager.compareVersions("0.1.2_dev1", "0.1.3") < 0)
    }

    @Test
    fun `位数不同的版本号按缺失段补零比较`() {
        // "0.1" 等价于 "0.1.0"
        assertEquals(0, UpdateManager.compareVersions("0.1", "0.1.0"))
        assertTrue(UpdateManager.compareVersions("0.1.1", "0.1") > 0)
        assertTrue(UpdateManager.compareVersions("0.2", "0.1.9") > 0)
    }

    @Test
    fun `忽略前后空白与分隔符差异`() {
        assertEquals(0, UpdateManager.compareVersions(" v0.1.4 ", "0.1.4"))
        assertEquals(0, UpdateManager.compareVersions("0.1.4", "0-1-4"))
    }
}
