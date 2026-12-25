package dev.rootiest.status

import android.app.Application
import android.os.Looper
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.StatusView
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

// Who the account menu names while the background job runs behind the open app.
@RunWith(RobolectricTestRunner::class)
class StatusViewModelTest {
    @get:Rule val offline = Offline()

    private val context: Application = RuntimeEnvironment.getApplication()

    private fun answer(staff: Boolean) = StatusView(Now = Instant.now().toString(), Level = "ok", Headline = "h", Admin = staff, ShowServers = staff)

    @Test
    fun theMenuFollowsWhatTheBackgroundJobLearnsOfTheSignIn() {
        val auth = AuthStore.forStatus(context)
        val sent = signIn(auth)
        val vm = StatusViewModel(context)
        fun fetched(view: StatusView) { // by the background job
            StatusUpdates.publish(view, auth.answered(sent, view))
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals("Chris", vm.state.value.signedInAs)

        fetched(answer(staff = false)) // the hub answers as the public: the menu offers Sign in, over the public's list
        assertNull(vm.state.value.signedInAs)
        assertEquals(false, vm.state.value.view?.Admin)
        assertNull(vm.state.value.viewFor)

        fetched(answer(staff = true)) // another host still counts it
        assertEquals("Chris", vm.state.value.signedInAs)
        assertEquals("Chris", vm.state.value.viewFor)
    }
}
