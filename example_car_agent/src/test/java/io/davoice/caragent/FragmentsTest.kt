package io.davoice.caragent

import io.davoice.caragent.flow.fixMisheardCommand
import org.junit.Assert.assertEquals
import org.junit.Test

// "Set the temperature to 23 degrees" heard as "Said the temperature to 23 degrees" (flow/Transcript.kt).
// The same cases as the React Native app's fragments.test.ts.
class FragmentsTest {
    @Test fun `a sentence that starts with said is the command set (en only), reported speech stays as heard`() {
        assertEquals("Set the temperature to 23 degrees.", fixMisheardCommand("Said the temperature to 23 degrees.", "en"))
        assertEquals("Set the fan to 3", fixMisheardCommand("said the fan to 3", "en"))
        assertEquals("Okay. Set it to 21.", fixMisheardCommand("Okay. Said it to 21.", "en"))
        assertEquals("He said the temperature was 23.", fixMisheardCommand("He said the temperature was 23.", "en"))
        assertEquals("She said it was cold yesterday.", fixMisheardCommand("She said it was cold yesterday.", "en"))
        assertEquals("Said hello to him.", fixMisheardCommand("Said hello to him.", "en"))
        assertEquals("Said the temperature to 23 degrees.", fixMisheardCommand("Said the temperature to 23 degrees.", "pt-BR"))
    }
}
