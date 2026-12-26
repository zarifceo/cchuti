package app.chhuti

import kotlinx.serialization.json.*

/** Answers like supabase/tests/model.mjs does, so nothing here needs a key. [trouble] lets the next call fail. */
internal class AstraStandIn {
    val seen = mutableListOf<JsonObject>()
    var trouble: Exception? = null
    var left = """{"actions":41,"plans":7,"scans":18}"""
    var wait: (suspend (String) -> Unit)? = null
    /** Instead of the usual answer of an action. */
    val own = mutableMapOf<String, String>()
    val api = Astra(call = { body -> answer(body) })
    fun asked(action: String) = seen.filter { it.getValue("action").jsonPrimitive.content == action }

    private suspend fun answer(body: JsonObject): JsonObject {
        synchronized(seen) { seen += body }
        val action = body.getValue("action").jsonPrimitive.content
        wait?.invoke(action)
        trouble?.let { throw it }
        val bn = body.getValue("locale").jsonPrimitive.content == "bn"
        val said = own[action] ?: usual(action, body, bn)
        return Json.parseToJsonElement("""{"result":$said,"left":$left}""").jsonObject
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun usual(action: String, body: JsonObject, bn: Boolean): String {
        fun say(en: String, bengali: String) = if (bn) bengali else en
        val trip = body["trip"] as? JsonObject
        val places = (body["places"] as? JsonArray).orEmpty().map { it.jsonObject }
        val days = (trip?.get("days") as? JsonArray).orEmpty().map { it.jsonObject }
        return when (action) {
            "plan" -> buildJsonObject {
                put("title", say("Slow days by the sea", "সাগরপাড়ে ধীর দিন"))
                put("intro", say("Two sights a day at most, with the hot hours kept free. You are back at the hotel before dark every evening.", "দিনে বড়জোর দুই-তিনটা জায়গা, দুপুরের গরমে বিশ্রাম। প্রতিদিন সন্ধ্যার আগেই হোটেলে ফেরা।"))
                val rest = places.toMutableList()
                putJsonArray("days") { days.forEachIndexed { i, day -> addJsonObject {
                    put("date", day.text("date")); put("title", listOf(say("Arrive and look around", "পৌঁছে একটু ঘোরা"), say("The old town, early", "সকালে পুরোনো শহর"), say("Water and shade", "পানি আর ছায়া"))[i % 3])
                    put("note", say("Take a taxi back in the evening, the last bus is full.", "সন্ধ্যায় ট্যাক্সিতে ফিরুন, শেষ বাসে ভিড় থাকে।"))
                    val own = rest.filter { place -> day["city"]?.jsonPrimitive?.contentOrNull.isNullOrEmpty() || place["city"] == day["city"] }.take(3); rest.removeAll(own)
                    putJsonArray("stops") { own.forEachIndexed { n, place -> addJsonObject { put("id", place.text("id")); put("time", listOf("09:00", "11:30", "16:00")[n]); put("minutes", 75); put("why", say("Quiet before ten, and there is shade for your parents to sit.", "দশটার আগে ভিড় কম, আর বসার মতো ছায়া আছে।")) } } }
                } } }
                putJsonArray("tips") { add(say("Carry small notes, taxis rarely have change.", "খুচরা টাকা রাখুন, ট্যাক্সিতে ভাংতি কম থাকে।")) }
                putJsonArray("packing") { add(say("A light umbrella", "হালকা ছাতা")) }
            }.toString()
            "match" -> buildJsonObject {
                put("intro", say("Three places where your days go further than your money.", "এই তিন জায়গায় অল্প খরচে অনেকটা ঘোরা যায়।"))
                putJsonArray("picks") { body.getValue("options").jsonArray.take(3).forEach { addJsonObject { put("id", it.jsonObject.text("id")); put("headline", say("Sea, markets and easy days", "সাগর, বাজার আর সহজ দিন"))
                    put("why", say("Short walks, halal food nearly everywhere, and the sea within ten minutes.", "অল্প হাঁটা, প্রায় সবখানে হালাল খাবার, আর দশ মিনিটেই সাগর।")); put("watch", say("Boats stop when the sea is rough.", "সাগর উত্তাল থাকলে নৌকা চলে না।")) } } }
            }.toString()
            "guide" -> buildJsonObject {
                val stops = trip!!.getValue("stops").jsonArray.map { it.jsonObject }
                put("reply", say("I moved the longest walk to the cooler morning and put in a covered market for the rain.", "লম্বা হাঁটাটা সকালের ঠান্ডায় এনেছি, আর বৃষ্টির জন্য একটা ঢাকা বাজার রেখেছি।"))
                putJsonArray("ops") {
                    places.firstOrNull()?.let { addJsonObject { put("type", "add_stop"); put("place", it.text("id")); put("date", days[0].text("date")); put("time", "16:00"); put("minutes", 60); put("why", say("Under a roof, and open late.", "ছাদের নিচে, রাত পর্যন্ত খোলা।")) } }
                    stops.firstOrNull()?.let { addJsonObject { put("type", "move_stop"); put("stop", it.text("id")); put("date", days.last().text("date")); put("time", "09:30") } }
                    stops.getOrNull(1)?.let { addJsonObject { put("type", "remove_stop"); put("stop", it.text("id")); put("why", say("Too far in the rain.", "বৃষ্টিতে বেশি দূরে।")) } }
                    addJsonObject { put("type", "pack"); put("item", say("A light umbrella", "হালকা ছাতা")) }
                }
                putJsonArray("follow") { add(say("And where do we eat?", "আর খাব কোথায়?")); add(say("Keep the evening free", "সন্ধ্যাটা ফাঁকা রাখো")) }
            }.toString()
            "check" -> buildJsonObject {
                put("score", 72); putJsonArray("good") { add(say("Short ways on most days", "বেশির ভাগ দিনে পথ কম")) }
                putJsonArray("cards") {
                    addJsonObject { put("level", "warn"); put("title", say("The first day is long", "প্রথম দিনটা লম্বা")); put("text", say("You land in the morning. Shorten the first visit.", "সকালে পৌঁছাবেন। প্রথম জায়গায় কম সময় রাখুন।")); put("date", days[0].text("date"))
                        putJsonArray("ops") { trip!!.getValue("stops").jsonArray.firstOrNull()?.let { addJsonObject { put("type", "set_minutes"); put("stop", it.jsonObject.text("id")); put("minutes", 45) } } } }
                    addJsonObject { put("level", "tip"); put("title", say("Carry cash", "নগদ রাখুন")); put("text", say("The market takes no cards.", "বাজারে কার্ড চলে না।")); put("date", ""); putJsonArray("ops") {} }
                }
            }.toString()
            "import" -> """{"bookings":[{"kind":"Flight","name":"BG 388 Dhaka to Bangkok","date":"2027-02-08","time":"10:45","address":"Hazrat Shahjalal International Airport","details":"Terminal 1, 30 kg","code":"X7K2PQ"},{"kind":"Stay","name":"Riverside Inn","date":"","time":"14:00","address":"Charoen Krung 24","details":"2 rooms","code":""}],
                "places":[{"name":"Wat Arun","city":"Bangkok","country":"Thailand","note":"","day":2},{"name":"Aunt Mim's noodle stall","city":"Bangkok","country":"Thailand","note":"","day":null}],"costs":[{"label":"Tickets","amount":41250,"currency":"BDT","date":"2027-01-03","category":"Transport"},{"label":"Deposit","amount":20,"currency":"XAU","date":"2027-01-03","category":"Stay"}],"unclear":["The check-in date of the hotel is cut off."]}"""
            "receipt" -> """{"merchant":"Krua Halal","date":"2027-02-09","currency":"THB","total":480,"category":"Food","items":[{"name":"Fried rice","amount":240},{"name":"Fish soup","amount":240}],"unclear":""}"""
            "place" -> """{"about":"${say("A temple covered in broken porcelain that glows at sunset. The steps are steep, the garden is not.", "ভাঙা চিনামাটিতে মোড়া মন্দির, সূর্যাস্তে ঝলমল করে। সিঁড়ি খাড়া, বাগানে হাঁটা সহজ।")}","tips":["${say("Cross by ferry", "ফেরিতে পার হোন")}"],"eat":["Khao mok"],"halal":"${say("Ask at the stalls by the pier.", "ঘাটের দোকানে জিজ্ঞেস করুন।")}","best":"${say("Before nine", "নয়টার আগে")}","avoid":"","phrase":{"text":"ฮาลาลไหม","say":"halal mai","meaning":"Is it halal?"}}"""
            "read" -> """{"language":"Thai","summary":"${say("A lunch menu with rice and noodles.", "ভাত আর নুডলসের দুপুরের মেনু।")}","lines":[{"text":"ข้าวผัดกุ้ง","translation":"${say("Fried rice with prawns", "চিংড়ি ফ্রাইড রাইস")}","note":"60 baht"},{"text":"ก๋วยเตี๋ยวหมู","translation":"${say("Noodles with pork", "শূকরের মাংসের নুডলস")}","note":""}],"halal":{"level":"ask","why":"${say("One dish has pork. The same pan may be used.", "একটি পদে শূকর আছে। একই কড়াই হতে পারে।")}"}}"""
            "phrases" -> """{"language":"Thai","phrases":[{"for":"${say("Thank you", "ধন্যবাদ")}","text":"ขอบคุณ","say":"khop khun"},{"for":"${say("Is it halal?", "এটা কি হালাল?")}","text":"อาหารนี้ฮาลาลไหม","say":"ahan ni halal mai"},{"for":"${say("Take me to this hotel", "এই হোটেলে নিয়ে চলুন")}","text":"ไปโรงแรมนี้","say":"pai rong raem ni"}]}"""
            else -> """{"title":"${say("Four days by the river", "নদীর পাড়ে চার দিন")}","story":"${say("You came for the temples and stayed for the ferries.", "মন্দির দেখতে গিয়ে নৌকার প্রেমে পড়লেন।")}","highlights":["Wat Arun"]}"""
        }
    }
}
