package com.samsung.health.mysteps.data

import android.content.Context
import org.json.JSONObject
import org.mozilla.javascript.Context as JsContext
import org.mozilla.javascript.Function
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.time.LocalDate

/** Runs only the bundled rules. User text crosses the interpreter as a JSON string argument. */
class CoachPocket(context: Context) {
    private val preferences = context.getSharedPreferences("wellness_privacy", Context.MODE_PRIVATE)
    private val source = context.assets.open("coach-pocket.js").bufferedReader().use { it.readText() }
    private var global: Scriptable? = null

    @Synchronized
    fun run(request: JSONObject, write: Boolean = true): JSONObject {
        val js = JsContext.enter()
        try {
            js.optimizationLevel = -1
            js.languageVersion = JsContext.VERSION_ES6
            val scope = global ?: js.initSafeStandardObjects().also {
                js.evaluateString(it, source, "coach-pocket", 1, null)
                global = it
            }
            val before = preferences.getString("coach_pocket_v1", "{}") ?: "{}"
            request.put("state", JSONObject(before))
            if (!request.has("day")) request.put("day", LocalDate.now().toString())
            val function = ScriptableObject.getProperty(scope, "coachPocketJSON") as Function
            val result = JSONObject(JsContext.toString(function.call(js, scope, scope, arrayOf(request.toString()))))
            val after = result.optJSONObject("state")?.toString()
            if (write && after != null && after != before) {
                check(preferences.edit().putString("coach_pocket_v1", after).commit())
            }
            return result
        } finally { JsContext.exit() }
    }
}
