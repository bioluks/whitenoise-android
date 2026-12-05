package dev.ipf.whitenoise.android.ui.onboarding

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue

/**
 * The entry actions remain usable at the safe bottom edge, including short RTL and large-text fixtures. When Welcome
 * offers the proxy entry, it sits under Sign Up and is the action that stays at the bottom.
 */
internal fun ComposeContentTestRule.assertWelcomeActionsAtBottom() {
    val signIn = onNodeWithTag("onboarding.welcome.sign_in").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    val signUp = onNodeWithTag("onboarding.welcome.sign_up").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    val signInBounds = signIn.getUnclippedBoundsInRoot()
    val signUpBounds = signUp.getUnclippedBoundsInRoot()
    assertTrue("Entry actions must not overlap", signInBounds.bottom <= signUpBounds.top)
    val proxyNodes = onAllNodesWithTag("onboarding.welcome.network").fetchSemanticsNodes()
    val lastBottom =
        if (proxyNodes.isEmpty()) {
            signUpBounds.bottom
        } else {
            val proxyBounds =
                onNodeWithTag("onboarding.welcome.network")
                    .assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp)
                    .getUnclippedBoundsInRoot()
            assertTrue("Proxy entry must sit below Sign Up", signUpBounds.bottom <= proxyBounds.top)
            proxyBounds.bottom
        }
    val bottomGap = onRoot().getUnclippedBoundsInRoot().bottom - lastBottom
    assertTrue("Entry actions must fit within the viewport (gap $bottomGap)", bottomGap >= 0.dp)
    assertTrue("Entry actions must stay at the bottom above padding/system navigation (gap $bottomGap)", bottomGap <= 48.dp)
}
