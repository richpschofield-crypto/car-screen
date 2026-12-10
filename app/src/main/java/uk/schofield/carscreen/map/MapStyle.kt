package uk.schofield.carscreen.map

/**
 * Map look for Car Screen, drawn from free OpenStreetMap tiles (OpenFreeMap, no account or key).
 * Day is orange to match the Astra's dash; night is orange-on-black.
 */
object MapStyle {

    private data class Colours(
        val land: String,
        val park: String,
        val water: String,
        val building: String,
        val minorRoad: String,
        val mainRoad: String,
        val bigRoad: String,
        val label: String,
        val halo: String,
    )

    private val day = Colours(
        land = "#F07A48",
        park = "#E8692F",
        water = "#B83C10",
        building = "#E4501C",
        minorRoad = "#FFD9C2",
        mainRoad = "#FFF1E6",
        bigRoad = "#1A0A04",
        label = "#1A0A04",
        halo = "#F07A48",
    )

    private val night = Colours(
        land = "#0A0503",
        park = "#120804",
        water = "#2A1408",
        building = "#170A05",
        minorRoad = "#5A2A12",
        mainRoad = "#A8461C",
        bigRoad = "#FF6A2E",
        label = "#D2602F",
        halo = "#0A0503",
    )

    /** The colour of the "you are here" arrow. */
    fun puckColour(nightMode: Boolean) = if (nightMode) "#FF6A2E" else "#1A0A04"

    private fun width(z10: Double, z18: Double) =
        """["interpolate",["exponential",1.5],["zoom"],10,$z10,18,$z18]"""

    private fun roadLayer(id: String, classes: List<String>, colour: String, w10: Double, w18: Double, minZoom: Int) = """
        {"id":"$id","type":"line","source":"omt","source-layer":"transportation","minzoom":$minZoom,
         "filter":["match",["get","class"],[${classes.joinToString(",") { "\"$it\"" }}],true,false],
         "layout":{"line-cap":"round","line-join":"round"},
         "paint":{"line-color":"$colour","line-width":${width(w10, w18)}}}
    """.trimIndent()

    fun json(nightMode: Boolean): String {
        val c = if (nightMode) night else day
        val layers = listOf(
            """{"id":"background","type":"background","paint":{"background-color":"${c.land}"}}""",
            """{"id":"landcover","type":"fill","source":"omt","source-layer":"landcover",
                "filter":["match",["get","class"],["wood","grass","farmland"],true,false],
                "paint":{"fill-color":"${c.park}","fill-opacity":0.6}}""",
            """{"id":"park","type":"fill","source":"omt","source-layer":"park","paint":{"fill-color":"${c.park}"}}""",
            """{"id":"water","type":"fill","source":"omt","source-layer":"water","paint":{"fill-color":"${c.water}"}}""",
            """{"id":"waterway","type":"line","source":"omt","source-layer":"waterway",
                "paint":{"line-color":"${c.water}","line-width":${width(1.0, 6.0)}}}""",
            """{"id":"building","type":"fill","source":"omt","source-layer":"building","minzoom":14,
                "paint":{"fill-color":"${c.building}","fill-opacity":0.8}}""",
            roadLayer("road-service", listOf("service", "track"), c.minorRoad, 0.2, 5.0, 14),
            roadLayer("road-minor", listOf("minor"), c.minorRoad, 0.4, 12.0, 12),
            roadLayer("road-mid", listOf("secondary", "tertiary"), c.mainRoad, 0.8, 16.0, 9),
            roadLayer("road-main", listOf("primary", "trunk"), c.mainRoad, 1.2, 20.0, 6),
            roadLayer("road-motorway", listOf("motorway"), c.bigRoad, 1.6, 22.0, 5),
            """{"id":"road-names","type":"symbol","source":"omt","source-layer":"transportation_name","minzoom":13,
                "layout":{"symbol-placement":"line","text-field":["get","name"],"text-font":["Noto Sans Regular"],
                          "text-size":13,"text-max-angle":30},
                "paint":{"text-color":"${c.label}","text-halo-color":"${c.halo}","text-halo-width":2}}""",
            """{"id":"places","type":"symbol","source":"omt","source-layer":"place",
                "filter":["match",["get","class"],["city","town","village","suburb","neighbourhood"],true,false],
                "layout":{"text-field":["get","name"],"text-font":["Noto Sans Bold"],
                          "text-size":["match",["get","class"],"city",20,"town",17,"village",15,13]},
                "paint":{"text-color":"${c.label}","text-halo-color":"${c.halo}","text-halo-width":2}}""",
        )
        return """
            {"version":8,"name":"car-screen-${if (nightMode) "night" else "day"}",
             "sources":{"omt":{"type":"vector","url":"https://tiles.openfreemap.org/planet"}},
             "glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
             "layers":[${layers.joinToString(",")}]}
        """.trimIndent()
    }
}
