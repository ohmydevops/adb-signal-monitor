package dev.ohmydevops.signalmonitor

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.json.JSONObject
import java.io.StringWriter

class ArchiveTest {
    @Test fun retentionAndExport() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            db.save(1,1,JSONObject())
            db.save(System.currentTimeMillis(),2,JSONObject().put("slot",2))
            db.prune(30)
            check(db.recent(Long.MAX_VALUE).size==1)
            val out=StringWriter()
            db.export(out)
            check(org.json.JSONArray(out.toString()).getJSONObject(0).getInt("slot")==2)
            db.clear()
            check(db.recent(Long.MAX_VALUE).isEmpty())
        }
    }
}
