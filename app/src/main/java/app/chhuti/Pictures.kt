package app.chhuti

// Stand-in until the photo data lands.
internal data class Shot(val f: String, val a: String, val l: String) { fun url(width: Int) = ""; val page get() = "" }
/** A dish worth trying. [local] is its name where it comes from, [halal] what a Muslim traveller can usually expect. */
internal data class Dish(val id: String, val name: String, val nameBn: String, val local: String? = null, val text: String = "", val textBn: String = "", val halal: String = "", val photo: Shot? = null)
internal class Gallery {
    fun guide(id: String?): Shot? = null
    fun place(id: String?): Shot? = null
    fun country(id: String?): Shot? = null
    fun food(countryId: String?): List<Dish> = emptyList()
}
