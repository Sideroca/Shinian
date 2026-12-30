package com.sideroca.shinian

import android.content.Intent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmokeTest {

    @org.junit.Before
    fun resetRepoBefore() {
        try { Repo.resetForRecovery() } catch (_: Throwable) {}
    }

    @org.junit.After
    fun resetRepoAfter() {
        try { Repo.resetForRecovery() } catch (_: Throwable) {}
    }

    @Test
    fun openHome() {
        Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    @Test
    fun openFolderPlain() {
        val app = RuntimeEnvironment.getApplication()
        Repo.init(app)
        val intent = Intent(app, FolderActivity::class.java).putExtra("name", "剧情")
        Robolectric.buildActivity(FolderActivity::class.java, intent).setup()
    }

    @Test
    fun openFolderWithWallNotes() {
        val app = RuntimeEnvironment.getApplication()
        Repo.init(app)
        val id1 = Repo.create("剧情")
        Repo.update(Repo.byId(id1)!!.copy(wall = "5", title = "带色卡"))
        val id2 = Repo.create("剧情")
        Repo.update(Repo.byId(id2)!!.copy(wall = "open:0", title = "带图卡"))
        val intent = Intent(app, FolderActivity::class.java).putExtra("name", "剧情")
        Robolectric.buildActivity(FolderActivity::class.java, intent).setup()
    }

    @Test
    fun openGlowLab() {
        Robolectric.buildActivity(GlowLabActivity::class.java).setup()
    }

    @Test
    fun openEditor() {
        val app = RuntimeEnvironment.getApplication()
        Repo.init(app)
        val id = Repo.create("剧情")
        val intent = Intent(app, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", id)
        Robolectric.buildActivity(com.sideroca.shinian.editor.FinalEditActivity::class.java, intent).setup()
    }
}
