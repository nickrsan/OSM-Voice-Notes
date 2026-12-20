package org.osm.voicenotes.core.model

import kotlinx.serialization.Serializable

/**
 * OpenStreetMap primitive element types supported by API v0.6 for tag attachment.
 * Creating a new object via voice note tag upload only supports [NODE] (point),
 * while attaching tags to an existing object supports [NODE], [WAY], and [RELATION].
 */
@Serializable
enum class OsmElementType(
    val osmApiPathSegment: String,
    val displayLabel: String
) {
    NODE(osmApiPathSegment = "node", displayLabel = "Point (Node)"),
    WAY(osmApiPathSegment = "way", displayLabel = "Line / Area (Way)"),
    RELATION(osmApiPathSegment = "relation", displayLabel = "Relation")
}

/**
 * Represents a single OpenStreetMap `key=value` tag suggestion with confidence score,
 * extraction reasoning, and official `wiki.openstreetmap.org` documentation links and guidance.
 */
@Serializable
data class OsmTag(
    val key: String,
    val value: String,
    val confidence: Float = 1.0f,
    val sourceReason: String? = null,
    val wikiGuidanceSummary: String = OsmPresetAndWikiCatalog.lookupWikiGuidance(key, value)
) {
    /** Formatted `key=value` tag representation. */
    val tagString: String
        get() = "$key=$value"

    /** Direct link to the `Tag:key=value` page on `wiki.openstreetmap.org`. */
    val wikiTagUrl: String
        get() = OsmPresetAndWikiCatalog.buildWikiTagUrl(key, value)

    /** Direct link to the `Key:key` documentation page on `wiki.openstreetmap.org`. */
    val wikiKeyUrl: String
        get() = OsmPresetAndWikiCatalog.buildWikiKeyUrl(key)
}

/**
 * A cohesive group of suggested OpenStreetMap tags corresponding to an OSM preset
 * (e.g., "Bench" -> `amenity=bench`, `backrest=yes`, `material=wood`) along with
 * geometry compatibility and `wiki.openstreetmap.org` documentation guidance.
 */
@Serializable
data class TagSuggestionBundle(
    val presetId: String,
    val presetDisplayName: String,
    val suggestedTags: List<OsmTag>,
    val geometryCompatibility: Set<OsmElementType> = setOf(
        OsmElementType.NODE,
        OsmElementType.WAY,
        OsmElementType.RELATION
    ),
    val wikiUrl: String,
    val wikiGuidance: String,
    val modelBackendUsed: String
)

/**
 * Member reference within an OpenStreetMap [OsmElementType.RELATION], preserved when
 * updating tags on an existing relation via `PUT /api/0.6/relation/{id}`.
 */
@Serializable
data class OsmRelationMember(
    val type: OsmElementType,
    val ref: Long,
    val role: String = ""
)

/**
 * Represents an existing OpenStreetMap element (`Node`, `Way`, or `Relation`) near the
 * staged voice note's coordinates returned by `GET /api/0.6/map.json?bbox=...`.
 *
 * Retains [version], [nodeIds] (for Ways), and [members] (for Relations) so tags can be
 * merged and uploaded without altering geometry.
 */
@Serializable
data class NearbyOsmElement(
    val elementId: Long,
    val elementType: OsmElementType,
    val version: Int,
    val centerLatitude: Double,
    val centerLongitude: Double,
    val distanceMeters: Double,
    val existingTags: Map<String, String>,
    val nodeIds: List<Long> = emptyList(),
    val members: List<OsmRelationMember> = emptyList()
) {
    val displayTitle: String
        get() {
            val primaryType = existingTags["amenity"]
                ?: existingTags["highway"]
                ?: existingTags["shop"]
                ?: existingTags["leisure"]
                ?: existingTags["tourism"]
                ?: existingTags["emergency"]
                ?: existingTags["public_transport"]
                ?: existingTags["man_made"]
                ?: existingTags["natural"]
                ?: existingTags["building"]
            val name = existingTags["name"]
            return when {
                !name.isNullOrBlank() && !primaryType.isNullOrBlank() ->
                    "$name ($primaryType)"
                !name.isNullOrBlank() ->
                    "$name (${elementType.displayLabel})"
                !primaryType.isNullOrBlank() ->
                    "${primaryType.replace('_', ' ').replaceFirstChar { it.uppercase() }} #${elementId}"
                else ->
                    "${elementType.displayLabel} #$elementId"
            }
        }

    val primaryTagSummary: String
        get() = existingTags.entries
            .take(4)
            .joinToString(", ") { "${it.key}=${it.value}" }
}

/**
 * Defines where the reviewer's selected OpenStreetMap tags will be uploaded:
 * - [CreateNewNode]: Creates a new point (`Node`) at the note's refined pin coordinates.
 *   (Drawing lines/polygons for new objects is out of scope.)
 * - [AttachToExistingElement]: Merges tags onto an existing `Node`, `Way`, or `Relation`.
 */
@Serializable
sealed interface TagUploadTarget {
    @Serializable
    data class CreateNewNode(
        val latitude: Double,
        val longitude: Double
    ) : TagUploadTarget

    @Serializable
    data class AttachToExistingElement(
        val element: NearbyOsmElement
    ) : TagUploadTarget
}

/**
 * Per-note choice determining what happens to the staged voice note after its
 * suggested OpenStreetMap tags are uploaded via a Changeset:
 * - [RESOLVE_WHOLE_NOTE]: The tag upload completely resolves the voice note; marks the note
 *   `UPLOADED` locally and purges the `.m4a` audio file (unless retention override is enabled)
 *   without creating a redundant remote text OSM Note.
 * - [KEEP_LOCAL_NOTE]: Uploads the tags to OpenStreetMap while keeping the voice note staged
 *   locally (`STAGED_NEEDS_REVIEW`) with its local audio and text intact for further follow-up.
 * - [UPLOAD_REMOTE_NOTE_TOO]: Uploads the tags to OpenStreetMap AND also uploads the voice note
 *   text (or comments on the selected nearby open note) to the remote OpenStreetMap Notes API v0.6,
 *   then marks the note `UPLOADED`.
 */
@Serializable
enum class TagUploadNoteDisposition(
    val displayTitle: String,
    val description: String
) {
    RESOLVE_WHOLE_NOTE(
        displayTitle = "Tag Upload Resolves Whole Note",
        description = "Marks this voice note as completed/uploaded and cleans up local audio without posting a separate text note."
    ),
    KEEP_LOCAL_NOTE(
        displayTitle = "Keep as Local Staged Note",
        description = "Uploads the tags to OpenStreetMap now, but keeps this voice note and its audio staged locally on your device."
    ),
    UPLOAD_REMOTE_NOTE_TOO(
        displayTitle = "Also Upload as Remote OSM Note",
        description = "Uploads the tags via an OSM Changeset AND posts the note text to the OpenStreetMap Notes API."
    )
}

/**
 * Summary of a completed OpenStreetMap API v0.6 Changeset tag upload.
 */
@Serializable
data class TagChangesetUploadResult(
    val changesetId: Long,
    val elementType: OsmElementType,
    val elementId: Long,
    val newVersion: Int,
    val appliedTags: Map<String, String>
)

/**
 * Curated OpenStreetMap Preset & Wiki Guidance Catalog (`wiki.openstreetmap.org`)
 * used by the on-device AI tag suggestion pipeline to ground natural-language voice notes
 * in community-approved OSM `key=value` tags, geometry constraints, and Wiki documentation.
 */
object OsmPresetAndWikiCatalog {

    const val WIKI_BASE_URL = "https://wiki.openstreetmap.org/wiki"

    /**
     * Builds the canonical `wiki.openstreetmap.org` documentation URL for a `key=value` tag.
     */
    fun buildWikiTagUrl(key: String, value: String): String {
        val cleanKey = key.trim()
        val cleanValue = value.trim()
        return if (cleanValue.isBlank() || cleanValue == "*") {
            buildWikiKeyUrl(cleanKey)
        } else {
            "$WIKI_BASE_URL/Tag:${cleanKey}%3D${cleanValue}"
        }
    }

    /**
     * Builds the canonical `wiki.openstreetmap.org` documentation URL for a tag `Key:key`.
     */
    fun buildWikiKeyUrl(key: String): String =
        "$WIKI_BASE_URL/Key:${key.trim()}"

    data class PresetDefinition(
        val presetId: String,
        val displayName: String,
        val primaryKey: String,
        val primaryValue: String,
        val additionalDefaultTags: Map<String, String> = emptyMap(),
        val keywords: List<String>,
        val geometryCompatibility: Set<OsmElementType> = setOf(
            OsmElementType.NODE,
            OsmElementType.WAY,
            OsmElementType.RELATION
        ),
        val wikiGuidance: String
    ) {
        val wikiUrl: String
            get() = buildWikiTagUrl(primaryKey, primaryValue)
    }

    val curatedPresets: List<PresetDefinition> = listOf(
        PresetDefinition(
            presetId = "amenity/bench",
            displayName = "Bench",
            primaryKey = "amenity",
            primaryValue = "bench",
            keywords = listOf("bench", "benches", "seat", "seating"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=bench): Use amenity=bench for a place for people to sit; combine with backrest=yes/no, material=*, and seats=*."
        ),
        PresetDefinition(
            presetId = "highway/street_lamp",
            displayName = "Street Lamp",
            primaryKey = "highway",
            primaryValue = "street_lamp",
            keywords = listOf("street lamp", "streetlamp", "streetlight", "street light", "lamp post", "lamppost"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:highway=street_lamp): Identifies an individual lighting pole along a road or footpath; for road lighting status use lit=yes/no on the highway way."
        ),
        PresetDefinition(
            presetId = "highway/crossing",
            displayName = "Pedestrian Crossing / Crosswalk",
            primaryKey = "highway",
            primaryValue = "crossing",
            keywords = listOf("crosswalk", "crossing", "pedestrian crossing", "zebra crossing"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:highway=crossing): Marks a pedestrian street crossing; combine with crossing=marked/unmarked/traffic_signals, tactile_paving=yes/no, and kerb=*."
        ),
        PresetDefinition(
            presetId = "amenity/waste_basket",
            displayName = "Waste Basket / Trash Bin",
            primaryKey = "amenity",
            primaryValue = "waste_basket",
            keywords = listOf("trash can", "trash bin", "waste basket", "rubbish bin", "garbage can", "litter bin"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:amenity=waste_basket): A small single container for disposing of litter in public spaces; combine with waste=trash/dog_excrement."
        ),
        PresetDefinition(
            presetId = "amenity/recycling",
            displayName = "Recycling Container",
            primaryKey = "amenity",
            primaryValue = "recycling",
            additionalDefaultTags = mapOf("recycling_type" to "container"),
            keywords = listOf("recycling", "recycle bin", "bottle bank", "glass recycling"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=recycling): Facilities for recycling waste; specify recycling_type=container or centre and recycling:glass/paper/cans=yes."
        ),
        PresetDefinition(
            presetId = "amenity/bicycle_parking",
            displayName = "Bicycle Parking",
            primaryKey = "amenity",
            primaryValue = "bicycle_parking",
            keywords = listOf("bike rack", "bicycle rack", "bicycle parking", "bike parking", "cycle stand"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=bicycle_parking): Parking space designed for bicycles; combine with bicycle_parking=stands/wall_loops/lockers, capacity=*, and covered=yes/no."
        ),
        PresetDefinition(
            presetId = "amenity/drinking_water",
            displayName = "Drinking Water Fountain",
            primaryKey = "amenity",
            primaryValue = "drinking_water",
            keywords = listOf("drinking water", "water fountain", "drinking fountain", "water tap", "bottle refill"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:amenity=drinking_water): A place where humans can obtain potable drinking water; combine with bottle=yes/no and wheelchair=yes/no."
        ),
        PresetDefinition(
            presetId = "amenity/toilets",
            displayName = "Public Toilets / Restroom",
            primaryKey = "amenity",
            primaryValue = "toilets",
            keywords = listOf("toilet", "toilets", "restroom", "public bathroom", "washroom", "lavatory"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=toilets): Publicly accessible toilets; combine with fee=yes/no, wheelchair=yes/no, access=yes/customers, and changing_table=yes/no."
        ),
        PresetDefinition(
            presetId = "emergency/defibrillator",
            displayName = "Defibrillator (AED)",
            primaryKey = "emergency",
            primaryValue = "defibrillator",
            keywords = listOf("defibrillator", "aed", "automated external defibrillator"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:emergency=defibrillator): Automated External Defibrillator (AED) for cardiac emergencies; combine with indoor=yes/no, access=*, and defibrillator:location=*."
        ),
        PresetDefinition(
            presetId = "emergency/fire_hydrant",
            displayName = "Fire Hydrant",
            primaryKey = "emergency",
            primaryValue = "fire_hydrant",
            keywords = listOf("fire hydrant", "hydrant"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:emergency=fire_hydrant): Active water connection point for firefighters; combine with fire_hydrant:type=pillar/underground/wall and colour=*."
        ),
        PresetDefinition(
            presetId = "highway/footway",
            displayName = "Footpath / Sidewalk",
            primaryKey = "highway",
            primaryValue = "footway",
            keywords = listOf("footpath", "footway", "sidewalk", "pavement", "pedestrian path", "walking path"),
            geometryCompatibility = setOf(OsmElementType.WAY, OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:highway=footway): Designated pedestrian path or sidewalk; combine with surface=*, lit=yes/no, wheelchair=*, and footway=sidewalk/crossing."
        ),
        PresetDefinition(
            presetId = "highway/cycleway",
            displayName = "Cycleway / Bike Lane",
            primaryKey = "highway",
            primaryValue = "cycleway",
            keywords = listOf("cycleway", "bike path", "bicycle path", "bike lane", "cycle track"),
            geometryCompatibility = setOf(OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:highway=cycleway): Dedicated route for cyclists; combine with surface=*, lit=yes/no, oneway=yes/no, and segregated=yes/no."
        ),
        PresetDefinition(
            presetId = "highway/path",
            displayName = "Shared or Unpaved Path / Trail",
            primaryKey = "highway",
            primaryValue = "path",
            keywords = listOf("trail", "hiking path", "shared path", "gravel path", "dirt path"),
            geometryCompatibility = setOf(OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:highway=path): Generic non-motorized multi-use or unpaved trail; combine with surface=*, sac_scale=*, foot=*, and bicycle=*."
        ),
        PresetDefinition(
            presetId = "highway/steps",
            displayName = "Steps / Stairs",
            primaryKey = "highway",
            primaryValue = "steps",
            keywords = listOf("steps", "stairs", "staircase", "stairway"),
            geometryCompatibility = setOf(OsmElementType.WAY, OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:highway=steps): Flights of steps on footways; combine with step_count=*, handrail=yes/no, ramp=yes/no, and tactile_paving=yes/no."
        ),
        PresetDefinition(
            presetId = "barrier/bollard",
            displayName = "Bollard",
            primaryKey = "barrier",
            primaryValue = "bollard",
            keywords = listOf("bollard", "bollards", "traffic post"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:barrier=bollard): Short vertical post preventing motor vehicles from entering; combine with bollard=fixed/removable/rising, bicycle=yes, and foot=yes."
        ),
        PresetDefinition(
            presetId = "barrier/kerb",
            displayName = "Curb / Kerb Ramp",
            primaryKey = "barrier",
            primaryValue = "kerb",
            keywords = listOf("curb", "kerb", "curb ramp", "dropped curb", "curb cut"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Key:kerb): Describes the height/profile of a curb at a crossing or sidewalk edge; use kerb=lowered/flush/raised/no and tactile_paving=yes/no."
        ),
        PresetDefinition(
            presetId = "highway/bus_stop",
            displayName = "Bus Stop",
            primaryKey = "highway",
            primaryValue = "bus_stop",
            additionalDefaultTags = mapOf("public_transport" to "platform", "bus" to "yes"),
            keywords = listOf("bus stop", "bus shelter", "transit stop"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY, OsmElementType.RELATION),
            wikiGuidance = "OSM Wiki (Tag:highway=bus_stop): A place where passengers board or alight a bus; combine with shelter=yes/no, bench=yes/no, tactile_paving=yes/no, and bin=yes/no."
        ),
        PresetDefinition(
            presetId = "amenity/cafe",
            displayName = "Cafe / Coffee Shop",
            primaryKey = "amenity",
            primaryValue = "cafe",
            keywords = listOf("cafe", "coffee shop", "espresso bar", "tea shop"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=cafe): Informal place offering coffee/tea and light snacks; combine with name=*, outdoor_seating=yes/no, wheelchair=*, and internet_access=wlan/no."
        ),
        PresetDefinition(
            presetId = "tourism/information",
            displayName = "Information Board / Guidepost",
            primaryKey = "tourism",
            primaryValue = "information",
            keywords = listOf("information board", "guidepost", "signpost", "trail map", "info board"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:tourism=information): Public information source for travelers; combine with information=board/guidepost/map/office."
        ),
        PresetDefinition(
            presetId = "natural/tree",
            displayName = "Tree",
            primaryKey = "natural",
            primaryValue = "tree",
            keywords = listOf("tree", "oak tree", "street tree", "pine tree"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:natural=tree): Lone or significant individual tree; combine with leaf_type=broadleaved/needleleaved and leaf_cycle=deciduous/evergreen."
        ),
        PresetDefinition(
            presetId = "leisure/picnic_table",
            displayName = "Picnic Table",
            primaryKey = "leisure",
            primaryValue = "picnic_table",
            keywords = listOf("picnic table", "picnic bench"),
            geometryCompatibility = setOf(OsmElementType.NODE),
            wikiGuidance = "OSM Wiki (Tag:leisure=picnic_table): Table with integrated benches for outdoor meals; combine with covered=yes/no and material=wood/metal/stone."
        ),
        PresetDefinition(
            presetId = "amenity/charging_station",
            displayName = "EV Charging Station",
            primaryKey = "amenity",
            primaryValue = "charging_station",
            keywords = listOf("charging station", "ev charger", "car charger", "electric vehicle charger"),
            geometryCompatibility = setOf(OsmElementType.NODE, OsmElementType.WAY),
            wikiGuidance = "OSM Wiki (Tag:amenity=charging_station): Facility for recharging electric vehicles or bicycles; combine with motorcar=yes/no, bicycle=yes/no, and capacity=*."
        )
    )

    private val keyGuidanceMap: Map<String, String> = mapOf(
        "amenity" to "OSM Wiki (Key:amenity): Covers community facilities including benches, drinking water, toilets, cafes, waste baskets, and bicycle parking.",
        "highway" to "OSM Wiki (Key:highway): Main key for identifying any road, street, footpath, cycleway, crossing, steps, bus stop, or street lamp.",
        "surface" to "OSM Wiki (Key:surface): Physical surface material of ways/areas (e.g., surface=asphalt, paved, unpaved, gravel, concrete, dirt, grass, cobblestone).",
        "smoothness" to "OSM Wiki (Key:smoothness): Physical usability of a way for wheeled vehicles/rollers (e.g., smoothness=excellent, good, intermediate, bad, very_bad).",
        "lit" to "OSM Wiki (Key:lit): Indicates whether a way or area is illuminated by artificial lighting at night (lit=yes or lit=no).",
        "wheelchair" to "OSM Wiki (Key:wheelchair): Indicates wheelchair accessibility (wheelchair=yes, limited, no, or designated).",
        "tactile_paving" to "OSM Wiki (Key:tactile_paving): Textured ground surface indicator at crossings, stairs, or platforms for visually impaired pedestrians (tactile_paving=yes/no).",
        "backrest" to "OSM Wiki (Key:backrest): Indicates whether a bench or seat has a backrest (backrest=yes or backrest=no).",
        "material" to "OSM Wiki (Key:material): Primary physical construction material of an object (e.g., material=wood, metal, stone, concrete, plastic).",
        "covered" to "OSM Wiki (Key:covered): Indicates whether an object is protected from rain/sun by a roof or canopy (covered=yes or covered=no).",
        "shelter" to "OSM Wiki (Key:shelter): Indicates whether a bus stop or waiting area includes a weather shelter (shelter=yes or shelter=no).",
        "kerb" to "OSM Wiki (Key:kerb): Indicates whether a curb is flush, lowered, raised, or absent (kerb=flush, lowered, raised, no).",
        "crossing" to "OSM Wiki (Key:crossing): Classifies pedestrian crossings (crossing=marked, unmarked, traffic_signals, island).",
        "access" to "OSM Wiki (Key:access): Legal access permission for general public use (access=yes, private, permissive, customers, no).",
        "bicycle" to "OSM Wiki (Key:bicycle): Legal access permission for cyclists (bicycle=yes, designated, dismount, no).",
        "foot" to "OSM Wiki (Key:foot): Legal access permission for pedestrians (foot=yes, designated, no).",
        "fee" to "OSM Wiki (Key:fee): Indicates whether a charge must be paid to use the facility (fee=yes or fee=no).",
        "indoor" to "OSM Wiki (Key:indoor): Indicates whether the feature is located inside a building (indoor=yes or indoor=no).",
        "handrail" to "OSM Wiki (Key:handrail): Indicates whether steps have a handrail (handrail=yes or handrail=no).",
        "maxspeed" to "OSM Wiki (Key:maxspeed): Maximum legal speed limit on a road or path (e.g., maxspeed=30 or maxspeed=20 mph)."
    )

    /**
     * Looks up human-readable OpenStreetMap Wiki guidance for a `key` / `value` pair.
     */
    fun lookupWikiGuidance(key: String, value: String): String {
        val normalizedKey = key.trim().lowercase()
        val normalizedValue = value.trim().lowercase()
        val matchingPreset = curatedPresets.firstOrNull {
            it.primaryKey == normalizedKey && it.primaryValue == normalizedValue
        }
        if (matchingPreset != null) {
            return matchingPreset.wikiGuidance
        }
        return keyGuidanceMap[normalizedKey]
            ?: "OSM Wiki (${buildWikiTagUrl(normalizedKey, normalizedValue)}): Consult wiki.openstreetmap.org for community conventions on $normalizedKey=$normalizedValue."
    }

    /**
     * Analyzes natural-language voice note text (plus any nearby existing OSM elements)
     * and generates grounded [TagSuggestionBundle] candidates with `wiki.openstreetmap.org` guidance.
     */
    fun generateTagSuggestionBundles(
        noteText: String,
        nearbyElements: List<NearbyOsmElement> = emptyList(),
        modelBackendLabel: String = "HybridPresetWikiEngine"
    ): List<TagSuggestionBundle> {
        val normalizedText = VoiceHashtagParser.normalizeSpokenHashtags(noteText).lowercase()
        if (normalizedText.isBlank()) return emptyList()

        val extractedAttributes = extractAttributeTags(normalizedText)
        val matchedPresets = mutableListOf<PresetDefinition>()

        // 1. Match explicit keywords from curated OSM presets
        for (preset in curatedPresets) {
            if (preset.keywords.any { keyword -> normalizedText.contains(keyword) }) {
                matchedPresets.add(preset)
            }
        }

        // 2. Match spoken or typed hashtags (e.g. #wheelchair, #streetlamp, #bench)
        val hashtags = VoiceHashtagParser.extractHashtags(noteText)
        for (tag in hashtags) {
            val token = tag.removePrefix("#").lowercase()
            curatedPresets.firstOrNull {
                it.primaryValue.replace("_", "") == token.replace("_", "") ||
                    it.keywords.any { kw -> kw.replace(" ", "") == token }
            }?.let { preset ->
                if (preset !in matchedPresets) matchedPresets.add(preset)
            }
        }

        val bundles = mutableListOf<TagSuggestionBundle>()

        for (preset in matchedPresets) {
            val tags = mutableListOf<OsmTag>()
            tags.add(
                OsmTag(
                    key = preset.primaryKey,
                    value = preset.primaryValue,
                    confidence = 0.95f,
                    sourceReason = "Matched '${preset.displayName}' in voice note transcript",
                    wikiGuidanceSummary = preset.wikiGuidance
                )
            )
            preset.additionalDefaultTags.forEach { (k, v) ->
                tags.add(
                    OsmTag(
                        key = k,
                        value = v,
                        confidence = 0.90f,
                        sourceReason = "Companion tag for ${preset.displayName}",
                        wikiGuidanceSummary = lookupWikiGuidance(k, v)
                    )
                )
            }
            extractedAttributes
                .filter { attr -> attr.key != preset.primaryKey }
                .forEach { attr -> tags.add(attr) }

            bundles.add(
                TagSuggestionBundle(
                    presetId = preset.presetId,
                    presetDisplayName = preset.displayName,
                    suggestedTags = tags.distinctBy { "${it.key}=${it.value}" },
                    geometryCompatibility = preset.geometryCompatibility,
                    wikiUrl = preset.wikiUrl,
                    wikiGuidance = preset.wikiGuidance,
                    modelBackendUsed = modelBackendLabel
                )
            )
        }

        // 3. If the note describes attributes (e.g. "unlit asphalt surface, no wheelchair access")
        // without naming a primary POI preset, or if nearby elements exist that can receive attributes:
        if (bundles.isEmpty() && extractedAttributes.isNotEmpty()) {
            val firstAttr = extractedAttributes.first()
            val targetHint = nearbyElements.firstOrNull()?.displayTitle ?: "Map Feature"
            bundles.add(
                TagSuggestionBundle(
                    presetId = "attributes/property_update",
                    presetDisplayName = "Attribute Tags for $targetHint",
                    suggestedTags = extractedAttributes.distinctBy { "${it.key}=${it.value}" },
                    geometryCompatibility = setOf(
                        OsmElementType.NODE,
                        OsmElementType.WAY,
                        OsmElementType.RELATION
                    ),
                    wikiUrl = firstAttr.wikiKeyUrl,
                    wikiGuidance = firstAttr.wikiGuidanceSummary,
                    modelBackendUsed = modelBackendLabel
                )
            )
        }

        return bundles
    }

    /**
     * Extracts secondary OpenStreetMap property/attribute tags (`surface`, `lit`, `wheelchair`,
     * `backrest`, `material`, `tactile_paving`, `kerb`, `covered`, `shelter`, `smoothness`, `fee`, etc.)
     * from natural-language phrasing in the voice note.
     */
    fun extractAttributeTags(lowerText: String): List<OsmTag> {
        val attributes = mutableListOf<OsmTag>()

        // Backrest
        when {
            lowerText.contains("no backrest") || lowerText.contains("without backrest") || lowerText.contains("backless") ->
                attributes.add(
                    OsmTag(
                        key = "backrest",
                        value = "no",
                        confidence = 0.92f,
                        sourceReason = "Detected 'no backrest' modifier",
                        wikiGuidanceSummary = lookupWikiGuidance("backrest", "no")
                    )
                )
            lowerText.contains("with backrest") || lowerText.contains("has backrest") || lowerText.contains("backrest") ->
                attributes.add(
                    OsmTag(
                        key = "backrest",
                        value = "yes",
                        confidence = 0.92f,
                        sourceReason = "Detected 'backrest' modifier",
                        wikiGuidanceSummary = lookupWikiGuidance("backrest", "yes")
                    )
                )
        }

        // Material
        val materialMappings = listOf(
            listOf("wooden", "wood") to "wood",
            listOf("metal", "steel", "iron", "aluminum") to "metal",
            listOf("stone", "granite") to "stone",
            listOf("concrete") to "concrete",
            listOf("plastic") to "plastic"
        )
        for ((tokens, osmVal) in materialMappings) {
            if (tokens.any { token -> Regex("""\b$token\b""").containsMatchIn(lowerText) }) {
                // Only add material=* if not purely talking about a road surface
                if (osmVal != "concrete" || lowerText.contains("bench") || lowerText.contains("table") || lowerText.contains("bollard")) {
                    attributes.add(
                        OsmTag(
                            key = "material",
                            value = osmVal,
                            confidence = 0.88f,
                            sourceReason = "Detected material '$osmVal'",
                            wikiGuidanceSummary = lookupWikiGuidance("material", osmVal)
                        )
                    )
                    break
                }
            }
        }

        // Lighting (lit=yes/no)
        when {
            Regex("""\b(unlit|not lit|no lighting|dark at night|no street lights|broken light)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "lit",
                        value = "no",
                        confidence = 0.93f,
                        sourceReason = "Detected unlit / missing lighting description",
                        wikiGuidanceSummary = lookupWikiGuidance("lit", "no")
                    )
                )
            Regex("""\b(well lit|lit at night|illuminated|has lighting)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "lit",
                        value = "yes",
                        confidence = 0.91f,
                        sourceReason = "Detected illuminated / lit description",
                        wikiGuidanceSummary = lookupWikiGuidance("lit", "yes")
                    )
                )
        }

        // Wheelchair accessibility
        when {
            Regex("""\b(not wheelchair accessible|no wheelchair|inaccessible for wheelchairs|missing curb ramp|high curb)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "wheelchair",
                        value = "no",
                        confidence = 0.91f,
                        sourceReason = "Detected barrier to wheelchair access",
                        wikiGuidanceSummary = lookupWikiGuidance("wheelchair", "no")
                    )
                )
            Regex("""\b(limited wheelchair|assisted wheelchair)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "wheelchair",
                        value = "limited",
                        confidence = 0.89f,
                        sourceReason = "Detected limited wheelchair accessibility",
                        wikiGuidanceSummary = lookupWikiGuidance("wheelchair", "limited")
                    )
                )
            Regex("""\b(wheelchair accessible|wheelchair ramp|#wheelchair|wheelchair friendly)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "wheelchair",
                        value = "yes",
                        confidence = 0.90f,
                        sourceReason = "Detected wheelchair accessibility indicator",
                        wikiGuidanceSummary = lookupWikiGuidance("wheelchair", "yes")
                    )
                )
        }

        // Surface
        val surfaceMappings = listOf(
            "asphalt" to "asphalt",
            "gravel" to "gravel",
            "unpaved" to "unpaved",
            "paved" to "paved",
            "cobblestone" to "cobblestone",
            "dirt" to "dirt",
            "grass" to "grass",
            "concrete" to "concrete"
        )
        for ((token, osmVal) in surfaceMappings) {
            if (Regex("""\b$token\b""").containsMatchIn(lowerText)) {
                attributes.add(
                    OsmTag(
                        key = "surface",
                        value = osmVal,
                        confidence = 0.90f,
                        sourceReason = "Detected surface type '$osmVal'",
                        wikiGuidanceSummary = lookupWikiGuidance("surface", osmVal)
                    )
                )
                break
            }
        }

        // Tactile paving
        when {
            Regex("""\b(no tactile paving|missing tactile paving)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "tactile_paving",
                        value = "no",
                        confidence = 0.92f,
                        sourceReason = "Detected missing tactile paving",
                        wikiGuidanceSummary = lookupWikiGuidance("tactile_paving", "no")
                    )
                )
            Regex("""\b(tactile paving|blister paving|truncated domes)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "tactile_paving",
                        value = "yes",
                        confidence = 0.92f,
                        sourceReason = "Detected tactile paving presence",
                        wikiGuidanceSummary = lookupWikiGuidance("tactile_paving", "yes")
                    )
                )
        }

        // Kerb / Curb profile
        when {
            Regex("""\b(missing curb ramp|no curb ramp|raised curb|high curb)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "kerb",
                        value = "raised",
                        confidence = 0.88f,
                        sourceReason = "Detected raised curb / missing curb ramp",
                        wikiGuidanceSummary = lookupWikiGuidance("kerb", "raised")
                    )
                )
            Regex("""\b(flush curb|flush kerb)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "kerb",
                        value = "flush",
                        confidence = 0.90f,
                        sourceReason = "Detected flush curb",
                        wikiGuidanceSummary = lookupWikiGuidance("kerb", "flush")
                    )
                )
            Regex("""\b(lowered curb|dropped curb|curb ramp|curb cut)\b""").containsMatchIn(lowerText) ->
                attributes.add(
                    OsmTag(
                        key = "kerb",
                        value = "lowered",
                        confidence = 0.90f,
                        sourceReason = "Detected lowered curb ramp",
                        wikiGuidanceSummary = lookupWikiGuidance("kerb", "lowered")
                    )
                )
        }

        // Covered / Shelter
        if (Regex("""\b(covered|under roof|roofed)\b""").containsMatchIn(lowerText)) {
            attributes.add(
                OsmTag(
                    key = "covered",
                    value = "yes",
                    confidence = 0.87f,
                    sourceReason = "Detected covered / roofed structure",
                    wikiGuidanceSummary = lookupWikiGuidance("covered", "yes")
                )
            )
        }
        if (Regex("""\b(no shelter|unsheltered)\b""").containsMatchIn(lowerText)) {
            attributes.add(
                OsmTag(
                    key = "shelter",
                    value = "no",
                    confidence = 0.89f,
                    sourceReason = "Detected missing shelter",
                    wikiGuidanceSummary = lookupWikiGuidance("shelter", "no")
                )
            )
        } else if (Regex("""\b(with shelter|has shelter|bus shelter)\b""").containsMatchIn(lowerText)) {
            attributes.add(
                OsmTag(
                    key = "shelter",
                    value = "yes",
                    confidence = 0.89f,
                    sourceReason = "Detected shelter presence",
                    wikiGuidanceSummary = lookupWikiGuidance("shelter", "yes")
                )
            )
        }

        // Potholes / Smoothness
        if (Regex("""\b(pothole|potholes|bad surface|rough surface|broken pavement)\b""").containsMatchIn(lowerText)) {
            attributes.add(
                OsmTag(
                    key = "smoothness",
                    value = "bad",
                    confidence = 0.86f,
                    sourceReason = "Detected pothole / rough surface condition",
                    wikiGuidanceSummary = lookupWikiGuidance("smoothness", "bad")
                )
            )
        }

        return attributes
    }
}
