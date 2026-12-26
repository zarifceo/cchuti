package app.chhuti

// Stand-in until the photo data lands.
internal data class Shot(val f: String, val a: String, val l: String) { fun url(width: Int) = ""; val page get() = "" }
internal class Gallery { fun guide(id: String?): Shot? = null; fun place(id: String?): Shot? = null; fun country(id: String?): Shot? = null }
