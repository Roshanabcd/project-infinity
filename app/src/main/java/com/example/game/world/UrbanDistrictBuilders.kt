package com.example.game.world

import com.example.game.math.Vec3

/**
 * Builds the 4 central & northern/western metropolitan districts of the 600m x 600m world:
 * - District 1: Sunset District (preserved Phase 1 core + upgraded architectural & street details)
 * - District 2: Downtown Financial District (skyscrapers, hotels, shopping galleria, underground parking)
 * - District 3: Residential Neighborhood (varied pitched-roof houses, apartments, yards, playground, shops)
 * - District 6: Government & Public Services District (City Hall, Hospital, Police HQ, Fire Station, gardens)
 */
object UrbanDistrictBuilders {

    // =========================================================================
    // DISTRICT 1 — SUNSET DISTRICT (X in [-100..+100], Z in [-100..+100])
    // Preserves ALL Phase 1 coordinates & landmarks so existing saves & tests work seamlessly.
    // =========================================================================
    fun buildSunsetDistrict(ctx: WorldBuildContext) {
        val h = 0.14f
        val blocks = listOf(
            Triple("block_nw", -72f to -8f, -72f to -8f),
            Triple("block_ne", 8f to 72f, -72f to -8f),
            Triple("block_sw", -72f to -8f, 8f to 72f),
            Triple("block_se", 8f to 72f, 8f to 72f)
        )
        for ((name, xRange, zRange) in blocks) {
            ctx.addBox(
                id = "sidewalk_$name",
                texture = TextureType.SIDEWALK,
                minX = xRange.first, minY = 0f, minZ = zRange.first,
                maxX = xRange.second, maxY = h, maxZ = zRange.second,
                r = 0.86f, g = 0.85f, b = 0.82f,
                uvScaleX = 16f, uvScaleY = 16f,
                walkable = true, castShadow = false
            )
        }

        // Detailed Sunset central road markings & zebra crosswalks
        val y0 = 0.015f; val y1 = 0.032f
        for (sign in listOf(-1f, 1f)) {
            val sStart = if (sign > 0) 11f else -71f
            val sEnd = if (sign > 0) 71f else -11f
            ctx.addBox("yellow_ns_a_$sign", TextureType.ROAD_MARKING, -0.22f, y0, sStart, -0.06f, y1, sEnd, 0.95f, 0.78f, 0.18f, castShadow = false)
            ctx.addBox("yellow_ns_b_$sign", TextureType.ROAD_MARKING, 0.06f, y0, sStart, 0.22f, y1, sEnd, 0.95f, 0.78f, 0.18f, castShadow = false)
            ctx.addBox("yellow_ew_a_$sign", TextureType.ROAD_MARKING, sStart, y0, -0.22f, sEnd, y1, -0.06f, 0.95f, 0.78f, 0.18f, castShadow = false)
            ctx.addBox("yellow_ew_b_$sign", TextureType.ROAD_MARKING, sStart, y0, 0.06f, sEnd, y1, 0.22f, 0.95f, 0.78f, 0.18f, castShadow = false)
        }
        for (i in -3..3) {
            val off = i * 2.0f
            ctx.addBox("xwalk_n_$i", TextureType.ROAD_MARKING, off - 0.45f, y0, -10.8f, off + 0.45f, y1, -8.1f, 0.95f, 0.95f, 0.97f, castShadow = false)
            ctx.addBox("xwalk_s_$i", TextureType.ROAD_MARKING, off - 0.45f, y0, 8.1f, off + 0.45f, y1, 10.8f, 0.95f, 0.95f, 0.97f, castShadow = false)
            ctx.addBox("xwalk_w_$i", TextureType.ROAD_MARKING, -10.8f, y0, off - 0.45f, -8.1f, y1, off + 0.45f, 0.95f, 0.95f, 0.97f, castShadow = false)
            ctx.addBox("xwalk_e_$i", TextureType.ROAD_MARKING, 8.1f, y0, off - 0.45f, 10.8f, y1, off + 0.45f, 0.95f, 0.95f, 0.97f, castShadow = false)
        }

        // NW Quadrant: Infinity Park (preserved + upgraded animated fountain spray, flower beds & organic trees)
        ctx.addBox("park_lawn", TextureType.GRASS, -68.5f, 0.14f, -68.5f, -11.5f, 0.17f, -11.5f, 0.90f, 0.96f, 0.88f, 18f, 18f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(-68.5f, -68.5f, -11.5f, -11.5f, MinimapCategory.PARK))
        val cx = -40f; val cz = -40f
        ctx.addLandmark("lm_infinity_park", "Infinity Park", LandmarkType.PARK, DistrictId.SUNSET_DISTRICT, cx, cz)
        ctx.addBox("park_path_ns", TextureType.SIDEWALK, cx - 2.6f, 0.16f, -68.5f, cx + 2.6f, 0.19f, -11.5f, 0.88f, 0.86f, 0.80f, 2f, 16f, walkable = true, castShadow = false)
        ctx.addBox("park_path_ew", TextureType.SIDEWALK, -68.5f, 0.16f, cz - 2.6f, -11.5f, 0.19f, cz + 2.6f, 0.88f, 0.86f, 0.80f, 16f, 2f, walkable = true, castShadow = false)
        ctx.addBox("park_plaza", TextureType.SIDEWALK, cx - 9f, 0.16f, cz - 9f, cx + 9f, 0.20f, cz + 9f, 0.90f, 0.88f, 0.83f, 6f, 6f, walkable = true, castShadow = false)

        // Central Monumental Stone Fountain (Phase 3.3.4-O1 MeshOptimizer-optimized static GLB at (-40, 0.20, -40))
        // Preserves exact solid collision bounds & animated water spray above the sculpted 3.33m bronze spire.
        ctx.solidColliders.add(com.example.game.math.AABB(cx - 4.2f, 0.20f, cz - 4.2f, cx + 4.2f, 0.95f, cz + 4.2f, "fountain_rim"))
        ctx.solidColliders.add(com.example.game.math.AABB(cx - 0.85f, 0.95f, cz - 0.85f, cx + 0.85f, 2.7f, cz + 0.85f, "fountain_spire"))
        ctx.addMesh("fountain_jet", MeshType.CYLINDER, TextureType.WATER, Vec3(cx, 3.85f, cz), Vec3(0.36f, 1.05f, 0.36f), r = 0.65f, g = 0.94f, b = 1.0f, emissive = 0.38f, castShadow = false, animBehavior = AnimBehavior.FOUNTAIN_SPRAY)
        ctx.minimapRects.add(MinimapRect(cx - 4.2f, cz - 4.2f, cx + 4.2f, cz + 4.2f, MinimapCategory.WATER))

        // Flower beds & benches
        listOf(-47.5f to -45.5f, -32.5f to -45.5f, -47.5f to -34.5f, -32.5f to -34.5f).forEachIndexed { i, (bx, bz) ->
            ctx.addBox("park_bench_$i", TextureType.WOOD_BENCH, bx - 0.35f, 0.20f, bz - 1.1f, bx + 0.35f, 0.72f, bz + 1.1f, 0.76f, 0.52f, 0.32f, solid = true, minLodLevel = 1)
        }
        listOf(-50f to -30f, -30f to -30f, -50f to -50f, -30f to -50f).forEachIndexed { i, (fx, fz) ->
            val bloom = if (i % 2 == 0) Triple(0.90f, 0.42f, 0.56f) else Triple(0.95f, 0.74f, 0.24f)
            ctx.addFlowerBed("park_flowerbed_$i", fx, 0.17f, fz, 2.4f, 1.2f, bloom.first, bloom.second, bloom.third, minLod = 1)
            ctx.addBush("park_bush_$i", fx + 3.8f, 0.17f, fz, 0.92f, minLod = 1)
        }
        listOf(-58f to -40f, -22f to -40f, -40f to -58f, -40f to -22f).forEachIndexed { i, (gx, gz) ->
            ctx.addGrassClump("park_grass_$i", gx, 0.17f, gz, 1.1f, minLod = 2)
        }
        val parkTrees = listOf(
            -62f to -62f, -52f to -60f, -26f to -61f, -17f to -58f,
            -63f to -48f, -54f to -49f, -24f to -48f, -16f to -46f,
            -61f to -28f, -51f to -25f, -25f to -27f, -17f to -24f
        )
        parkTrees.forEachIndexed { idx, (tx, tz) ->
            val sc = 0.92f + (idx % 3) * 0.16f
            if (idx % 3 == 0) ctx.addPineTree("park_tree_$idx", tx, 0.17f, tz, sc, idx % 2)
            else ctx.addBroadleafTree("park_tree_$idx", tx, 0.17f, tz, sc, idx % 2)
        }

        // NE Quadrant: Sunset Commercial Towers (Exact Phase 1 Meridian position preserved: 14..36, -34..-14!)
        addCommercialTower(ctx, "tower_apex", 14f, -66f, 34f, -44f, 28f, Triple(0.68f, 0.84f, 0.96f), Triple(0.18f, 0.22f, 0.28f))
        addCommercialTower(ctx, "tower_horizon", 42f, -66f, 66f, -42f, 22f, Triple(0.76f, 0.86f, 0.90f), Triple(0.24f, 0.26f, 0.30f))
        addCommercialTower(ctx, "tower_meridian", 14f, -34f, 36f, -14f, 18f, Triple(0.84f, 0.80f, 0.72f), Triple(0.26f, 0.22f, 0.20f))
        addCommercialTower(ctx, "tower_vertex", 44f, -32f, 66f, -14f, 15f, Triple(0.72f, 0.88f, 0.86f), Triple(0.18f, 0.28f, 0.30f))
        ctx.addBroadleafTree("sunset_ne_tree_1", 39f, 0.14f, -54f, 0.88f, 1)
        ctx.addBroadleafTree("sunset_ne_tree_2", 39f, 0.14f, -22f, 0.88f, 1)

        // SW Quadrant: Sunset Residences
        addApartmentBlock(ctx, "res_north", -66f, 14f, -38f, 29f, 11.5f, Triple(0.88f, 0.58f, 0.44f))
        addApartmentBlock(ctx, "res_east", -29f, 14f, -14f, 44f, 13.5f, Triple(0.92f, 0.76f, 0.58f))
        addApartmentBlock(ctx, "res_west", -66f, 36f, -50f, 66f, 10.0f, Triple(0.84f, 0.66f, 0.54f))
        addApartmentBlock(ctx, "res_south", -42f, 52f, -14f, 66f, 12.0f, Triple(0.80f, 0.54f, 0.46f))
        ctx.addBox("res_courtyard_grass", TextureType.GRASS, -47f, 0.14f, 33f, -33f, 0.17f, 48f, 0.90f, 0.95f, 0.86f, 4f, 4f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(-47f, 33f, -33f, 48f, MinimapCategory.PARK))
        ctx.addBroadleafTree("res_tree_1", -40f, 0.17f, 40f, 1.05f, 0)

        // SE Quadrant: Sunset Market & Parking
        ctx.addBox("parking_surface", TextureType.PARKING_LOT, 13f, 0.14f, 13f, 45f, 0.16f, 47f, 0.88f, 0.88f, 0.92f, 6f, 6f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(13f, 13f, 45f, 47f, MinimapCategory.PARKING))
        ctx.addLandmark("lm_sunset_market", "Sunset Market & Parking", LandmarkType.MARKET, DistrictId.SUNSET_DISTRICT, 46f, 42f)
        for (i in 0..6) {
            val zLine = 16f + i * 4.2f
            ctx.addBox("park_stall_w_$i", TextureType.ROAD_MARKING, 14.5f, 0.16f, zLine, 21f, 0.18f, zLine + 0.14f, 0.95f, 0.95f, 0.95f, castShadow = false, minLodLevel = 1)
            ctx.addBox("park_stall_e_$i", TextureType.ROAD_MARKING, 37f, 0.16f, zLine, 43.5f, 0.18f, zLine + 0.14f, 0.95f, 0.95f, 0.95f, castShadow = false, minLodLevel = 1)
        }
        ctx.addBox("parking_booth", TextureType.STUCCO_SHOP, 27.5f, 0.16f, 14f, 30.5f, 3.0f, 17f, 0.82f, 0.86f, 0.90f, solid = true)
        addShopBuilding(ctx, "shop_cafe", 50f, 14f, 66f, 32f, 7.2f, Triple(0.95f, 0.86f, 0.74f), Triple(0.86f, 0.32f, 0.26f))
        addShopBuilding(ctx, "shop_tech", 50f, 36f, 66f, 52f, 8.5f, Triple(0.82f, 0.88f, 0.94f), Triple(0.16f, 0.56f, 0.82f))
        addShopBuilding(ctx, "shop_market", 14f, 52f, 44f, 66f, 7.8f, Triple(0.92f, 0.88f, 0.78f), Triple(0.22f, 0.68f, 0.44f))
        addShopBuilding(ctx, "shop_corner", 50f, 55f, 66f, 66f, 9.5f, Triple(0.90f, 0.78f, 0.68f), Triple(0.90f, 0.62f, 0.18f))

        // Streetlights, Bus Stops & Street Furniture along Sunset Arterials
        for (z in listOf(-56f, -24f, 24f, 56f)) {
            ctx.addStreetlight("sun_lamp_w_$z", -9.2f, 0.14f, z, 1f, 0f, if (z < 0) 0 else 1)
            ctx.addStreetlight("sun_lamp_e_$z", 9.2f, 0.14f, z, -1f, 0f, if (z < 0) 1 else 0)
        }
        ctx.addBusStop("sun_bus_1", 11.4f, 0.14f, -40f, rotate90 = true)
        ctx.addBusStop("sun_bus_2", -11.4f, 0.14f, 36f, rotate90 = true)
        ctx.addStreetFurnitureCluster("sun_prop_1", 11.0f, 0.14f, 12.5f)
        ctx.addStreetFurnitureCluster("sun_prop_2", -11.0f, 0.14f, -12.5f)
    }

    // =========================================================================
    // DISTRICT 2 — DOWNTOWN FINANCIAL DISTRICT (X in [-100..+100], Z in [-300..-100])
    // =========================================================================
    fun buildDowntownFinancial(ctx: WorldBuildContext) {
        // Sidewalk blocks flanking Financial Avenue (X=0) and Expressway (Z=-190)
        val swBlocks = listOf(
            Triple("dt_sw_sw", -70f to -10f, -178f to -90f),
            Triple("dt_sw_se", 10f to 70f, -178f to -90f),
            Triple("dt_sw_nw", -70f to -10f, -256f to -202f),
            Triple("dt_sw_ne", 10f to 70f, -256f to -202f)
        )
        for ((id, xr, zr) in swBlocks) {
            ctx.addBox(id, TextureType.SIDEWALK, xr.first, 0f, zr.first, xr.second, 0.14f, zr.second, 0.82f, 0.84f, 0.88f, 14f, 18f, walkable = true, castShadow = false)
        }

        // Iconic Stepped Glass Skyscrapers
        addSkyscraper(ctx, "dt_spire_one", 16f, -248f, 44f, -214f, 48f, Triple(0.58f, 0.80f, 0.96f), Triple(0.14f, 0.68f, 0.86f))
        addSkyscraper(ctx, "dt_titan_bank", -48f, -248f, -16f, -214f, 42f, Triple(0.68f, 0.78f, 0.88f), Triple(0.95f, 0.72f, 0.24f))
        addSkyscraper(ctx, "dt_aether_tower", 16f, -168f, 42f, -138f, 36f, Triple(0.64f, 0.86f, 0.84f), Triple(0.20f, 0.78f, 0.64f))
        addSkyscraper(ctx, "dt_nexus_corp", 46f, -168f, 66f, -134f, 29f, Triple(0.76f, 0.80f, 0.92f), Triple(0.42f, 0.52f, 0.92f))

        // Grand Meridian Hotel (West-South block with illuminated lobby canopy)
        addCommercialTower(ctx, "dt_grand_hotel", -64f, -168f, -38f, -124f, 26f, Triple(0.90f, 0.84f, 0.74f), Triple(0.32f, 0.24f, 0.20f))
        ctx.addBox("dt_hotel_sign", TextureType.SOLID_WHITE, -60f, 26.2f, -125f, -42f, 27.6f, -124f, 0.98f, 0.78f, 0.24f, emissive = 0.85f, castShadow = false)

        // Infinity Shopping Galleria (mid-rise atrium mall + plaza)
        addShopBuilding(ctx, "dt_galleria", -34f, -168f, -14f, -120f, 12.5f, Triple(0.88f, 0.90f, 0.94f), Triple(0.88f, 0.34f, 0.52f))

        // Underground Parking Garage Entrance Portal (SE Downtown block)
        ctx.addBox("dt_ug_portal_l", TextureType.CONCRETE_CIVIC, 16f, 0.14f, -120f, 18.2f, 4.4f, -104f, 0.65f, 0.68f, 0.72f, solid = true)
        ctx.addBox("dt_ug_portal_r", TextureType.CONCRETE_CIVIC, 30f, 0.14f, -120f, 32.2f, 4.4f, -104f, 0.65f, 0.68f, 0.72f, solid = true)
        ctx.addBox("dt_ug_portal_top", TextureType.CONCRETE_CIVIC, 16f, 4.0f, -120f, 32.2f, 5.2f, -104f, 0.56f, 0.58f, 0.64f, solid = true)
        ctx.addBox("dt_ug_sign_p", TextureType.SOLID_WHITE, 21f, 4.2f, -103.9f, 27.2f, 5.0f, -103.6f, 0.18f, 0.72f, 0.96f, emissive = 0.85f, castShadow = false)
        ctx.addBox("dt_ug_dark_back", TextureType.ASPHALT, 18.2f, 0.14f, -120f, 30f, 4.0f, -118f, 0.15f, 0.16f, 0.20f, solid = true)
        ctx.minimapRects.add(MinimapRect(16f, -120f, 32f, -104f, MinimapCategory.PARKING))

        // Public Downtown Plaza with modern sculpture & seating
        ctx.addBox("dt_plaza_deck", TextureType.CONCRETE_CIVIC, 46f, 0.14f, -248f, 66f, 0.22f, -214f, 0.84f, 0.86f, 0.90f, 5f, 7f, walkable = true, castShadow = false)
        ctx.addBox("dt_plaza_monument", TextureType.METAL_INDUSTRIAL, 55f, 0.22f, -233f, 57.5f, 7.8f, -230.5f, 0.22f, 0.78f, 0.92f, emissive = 0.28f, solid = true)
        ctx.addBroadleafTree("dt_tree_1", 50f, 0.22f, -242f, 0.95f, 0)
        ctx.addBroadleafTree("dt_tree_2", 62f, 0.22f, -220f, 0.95f, 1)
        ctx.addBroadleafTree("dt_tree_3", -56f, 0.14f, -230f, 1.0f, 1)
        ctx.addBusStop("dt_bus_1", 11.4f, 0.14f, -150f, rotate90 = true)
        ctx.addStreetlight("dt_lamp_1", -9.2f, 0.14f, -145f, 1f, 0f, 0)
        ctx.addStreetlight("dt_lamp_2", 9.2f, 0.14f, -145f, -1f, 0f, 1)
        ctx.addStreetlight("dt_lamp_3", -9.2f, 0.14f, -230f, 1f, 0f, 1)
        ctx.addStreetlight("dt_lamp_4", 9.2f, 0.14f, -230f, -1f, 0f, 0)
    }

    // =========================================================================
    // DISTRICT 3 — RESIDENTIAL NEIGHBORHOOD (X in [-300..-100], Z in [-100..+100])
    // =========================================================================
    fun buildResidentialNeighborhood(ctx: WorldBuildContext) {
        // Green neighborhood lawns & sidewalk quads
        val resQuads = listOf(
            Triple("res_quad_ne", -178f to -90f, -70f to -10f),
            Triple("res_quad_se", -178f to -90f, 10f to 70f),
            Triple("res_quad_nw", -268f to -202f, -70f to -10f),
            Triple("res_quad_sw", -268f to -202f, 10f to 70f)
        )
        for ((id, xr, zr) in resQuads) {
            ctx.addBox("${id}_sw", TextureType.SIDEWALK, xr.first, 0f, zr.first, xr.second, 0.14f, zr.second, 0.85f, 0.84f, 0.80f, 14f, 12f, walkable = true, castShadow = false)
            ctx.addBox("${id}_grass", TextureType.GRASS, xr.first + 3.5f, 0.14f, zr.first + 3.5f, xr.second - 3.5f, 0.16f, zr.second - 3.5f, 0.88f, 0.94f, 0.84f, 12f, 10f, walkable = true, castShadow = false)
        }

        // Varied Individual Suburban Houses with Pitched Roofs, Porches, Driveways & Fences
        val housePalette = listOf(
            Triple(0.92f, 0.86f, 0.76f) to Triple(0.58f, 0.28f, 0.22f),
            Triple(0.78f, 0.86f, 0.90f) to Triple(0.28f, 0.34f, 0.44f),
            Triple(0.94f, 0.80f, 0.68f) to Triple(0.46f, 0.30f, 0.24f),
            Triple(0.84f, 0.90f, 0.80f) to Triple(0.36f, 0.38f, 0.40f)
        )
        val houseSpots = listOf(
            Pair(-164f, -52f), Pair(-138f, -52f), Pair(-112f, -52f),
            Pair(-164f, -26f), Pair(-138f, -26f),
            Pair(-252f, -50f), Pair(-224f, -50f),
            Pair(-252f, -24f), Pair(-224f, -24f),
            Pair(-252f, 24f), Pair(-224f, 24f),
            Pair(-252f, 52f), Pair(-224f, 52f)
        )
        houseSpots.forEachIndexed { idx, (hx, hz) ->
            val (wall, roof) = housePalette[idx % housePalette.size]
            val rot = if (idx % 2 == 0) 0f else 90f
            addSuburbanHouse(ctx, "house_$idx", hx, hz, wall, roof, rot)
            if (idx % 2 == 0) {
                ctx.addBroadleafTree("res_yard_tree_$idx", hx + 8.5f, 0.16f, hz + 5.5f, 0.82f, minLod = 1)
            }
        }

        // Mid-rise Residential Apartments with Balconies (SE Residential quad)
        addApartmentBlock(ctx, "res_apt_west", -168f, 18f, -142f, 38f, 12.0f, Triple(0.86f, 0.68f, 0.56f))
        addApartmentBlock(ctx, "res_apt_east", -124f, 18f, -98f, 38f, 10.5f, Triple(0.82f, 0.78f, 0.68f))

        // Local Corner Shops
        addShopBuilding(ctx, "res_bakery", -116f, -34f, -98f, -16f, 6.4f, Triple(0.96f, 0.88f, 0.78f), Triple(0.88f, 0.44f, 0.22f))

        // Neighborhood Community Playground (SW corner of NE/SE quad: x in [-168..-132], z in [44..64])
        ctx.addBox("pg_sand", TextureType.SAND, -166f, 0.16f, 44f, -134f, 0.19f, 64f, 0.94f, 0.86f, 0.68f, 4f, 3f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(-166f, 44f, -134f, 64f, MinimapCategory.PARK))
        // Slide tower + swing frame + benches
        ctx.addBox("pg_tower", TextureType.WOOD_BENCH, -158f, 0.19f, 52f, -155f, 3.1f, 55f, 0.82f, 0.54f, 0.28f, solid = true)
        ctx.addMesh("pg_roof", MeshType.WEDGE_ROOF, TextureType.ROOF_TILE, Vec3(-156.5f, 3.7f, 53.5f), Vec3(3.4f, 1.2f, 3.4f), r = 0.88f, g = 0.26f, b = 0.24f)
        ctx.addBox("pg_slide", TextureType.SOLID_WHITE, -155f, 0.35f, 53f, -151f, 1.9f, 54f, 0.95f, 0.76f, 0.18f, solid = true, castShadow = false)
        ctx.addBox("pg_swing_top", TextureType.METAL_INDUSTRIAL, -145f, 2.8f, 50f, -140f, 3.0f, 50.25f, 0.24f, 0.64f, 0.88f)
        ctx.addBox("pg_swing_l", TextureType.METAL_INDUSTRIAL, -145.1f, 0.19f, 50f, -144.8f, 2.9f, 50.25f, 0.24f, 0.64f, 0.88f, solid = true)
        ctx.addBox("pg_swing_r", TextureType.METAL_INDUSTRIAL, -140.2f, 0.19f, 50f, -139.9f, 2.9f, 50.25f, 0.24f, 0.64f, 0.88f, solid = true)
        ctx.addBroadleafTree("pg_tree_1", -138f, 0.16f, 60f, 1.0f, 0)
        ctx.addBroadleafTree("pg_tree_2", -164f, 0.16f, 46f, 0.92f, 1)

        // Neighborhood streetlights & bus stop
        ctx.addStreetlight("res_lamp_1", -140f, 0.14f, -9.2f, 0f, 1f, 0)
        ctx.addStreetlight("res_lamp_2", -230f, 0.14f, 9.2f, 0f, -1f, 1)
        ctx.addBusStop("res_bus_1", -148f, 0.14f, -11.4f, rotate90 = false)
    }

    // =========================================================================
    // DISTRICT 6 — GOVERNMENT & PUBLIC SERVICES (X in [+100..+300], Z in [-300..-100])
    // =========================================================================
    fun buildGovernmentDistrict(ctx: WorldBuildContext) {
        val quads = listOf(
            Triple("civ_sw", 90f to 178f, -178f to -90f),
            Triple("civ_se", 202f to 276f, -178f to -90f),
            Triple("civ_nw", 90f to 178f, -256f to -202f),
            Triple("civ_ne", 202f to 276f, -256f to -202f)
        )
        for ((id, xr, zr) in quads) {
            ctx.addBox(id, TextureType.SIDEWALK, xr.first, 0f, zr.first, xr.second, 0.14f, zr.second, 0.86f, 0.86f, 0.84f, 16f, 14f, walkable = true, castShadow = false)
        }

        // 1. CITY HALL (NE Civic Block: grand neoclassical steps, pediment, columns, dome & waving flags)
        ctx.addLandmark("lm_city_hall", "Infinity City Hall", LandmarkType.CITY_HALL, DistrictId.GOVERNMENT_CIVIC, 238f, -228f)
        ctx.addBox("ch_steps_low", TextureType.CONCRETE_CIVIC, 218f, 0.14f, -210f, 260f, 0.65f, -206.5f, 0.90f, 0.88f, 0.84f, 8f, 1f, walkable = true, castShadow = false)
        ctx.addBox("ch_steps_hi", TextureType.CONCRETE_CIVIC, 220f, 0.65f, -210f, 258f, 1.15f, -208.2f, 0.92f, 0.90f, 0.86f, 8f, 1f, walkable = true, castShadow = false)
        ctx.addBox("ch_base", TextureType.CONCRETE_CIVIC, 214f, 0.14f, -246f, 264f, 1.4f, -210f, 0.92f, 0.90f, 0.86f, 8f, 6f, solid = true)
        ctx.addBox("ch_hall", TextureType.CONCRETE_CIVIC, 218f, 1.4f, -242f, 260f, 14.5f, -214f, 0.94f, 0.92f, 0.88f, 8f, 3f, solid = true)
        ctx.addBox("ch_entablature", TextureType.CONCRETE_CIVIC, 217f, 13.8f, -214.5f, 261f, 15.2f, -210.5f, 0.96f, 0.94f, 0.90f)
        ctx.addMesh("ch_pediment", MeshType.WEDGE_ROOF, TextureType.CONCRETE_CIVIC, Vec3(239f, 16.9f, -212.5f), Vec3(40f, 3.4f, 4.2f), r = 0.95f, g = 0.93f, b = 0.88f, minLodLevel = 1)
        ctx.addMesh("ch_dome_drum", MeshType.CYLINDER, TextureType.CONCRETE_CIVIC, Vec3(239f, 17.2f, -228f), Vec3(14f, 5.4f, 14f), r = 0.92f, g = 0.90f, b = 0.86f)
        ctx.addMesh("ch_dome_cap", MeshType.SPHERE_CANOPY, TextureType.METAL_INDUSTRIAL, Vec3(239f, 20.6f, -228f), Vec3(13.5f, 8.2f, 13.5f), r = 0.88f, g = 0.72f, b = 0.30f, shininess = 48f, specular = 0.65f)
        for (c in 0..5) {
            val cx = 221f + c * 7.2f
            ctx.addMesh("ch_col_$c", MeshType.CYLINDER, TextureType.CONCRETE_CIVIC, Vec3(cx, 7.6f, -212f), Vec3(1.1f, 12.4f, 1.1f), r = 0.96f, g = 0.95f, b = 0.92f, solid = true)
        }
        ctx.addFlagPole("ch_flag_1", 224f, 0.14f, -206f, 0.14f, 0.56f, 0.92f)
        ctx.addFlagPole("ch_flag_2", 254f, 0.14f, -206f, 0.95f, 0.68f, 0.18f)
        ctx.minimapRects.add(MinimapRect(214f, -246f, 264f, -210f, MinimapCategory.BUILDING_CIVIC))

        // 2. INFINITY GENERAL HOSPITAL (NW Civic Block: crisp medical tower + glowing red cross + rooftop helipad + ambulance bay)
        ctx.addLandmark("lm_hospital", "Infinity General Hospital", LandmarkType.HOSPITAL, DistrictId.GOVERNMENT_CIVIC, 134f, -228f)
        ctx.addBox("hosp_podium", TextureType.CONCRETE_CIVIC, 102f, 0.14f, -246f, 166f, 5.5f, -212f, 0.95f, 0.96f, 0.98f, 8f, 2f, solid = true)
        ctx.addBox("hosp_tower", TextureType.GLASS_COMMERCIAL, 114f, 5.5f, -242f, 154f, 22.0f, -218f, 0.88f, 0.94f, 0.98f, 6f, 5f, shininess = 44f, specular = 0.5f, solid = true)
        ctx.addBox("hosp_roof_parapet", TextureType.CONCRETE_CIVIC, 113.6f, 22.0f, -242.4f, 154.4f, 22.8f, -217.6f, 0.92f, 0.94f, 0.96f, castShadow = false)
        ctx.addMesh("hosp_helipad", MeshType.CYLINDER, TextureType.PARKING_LOT, Vec3(134f, 22.85f, -230f), Vec3(11.5f, 0.2f, 11.5f), r = 0.36f, g = 0.40f, b = 0.46f, castShadow = false, minLodLevel = 1)
        ctx.addBox("hosp_cross_v", TextureType.SOLID_WHITE, 132.8f, 12.5f, -217.8f, 135.2f, 19.5f, -217.4f, 0.94f, 0.16f, 0.16f, emissive = 0.85f, castShadow = false)
        ctx.addBox("hosp_cross_h", TextureType.SOLID_WHITE, 130.5f, 14.8f, -217.8f, 137.5f, 17.2f, -217.4f, 0.94f, 0.16f, 0.16f, emissive = 0.85f, castShadow = false)
        ctx.addBox("hosp_canopy", TextureType.SOLID_WHITE, 124f, 3.6f, -212f, 144f, 4.1f, -205f, 0.20f, 0.72f, 0.86f)
        ctx.addBox("hosp_canopy_col_l", TextureType.METAL_INDUSTRIAL, 124.4f, 0.14f, -205.6f, 125.0f, 3.6f, -205.0f, 0.84f, 0.88f, 0.92f, solid = true, castShadow = false, minLodLevel = 1)
        ctx.addBox("hosp_canopy_col_r", TextureType.METAL_INDUSTRIAL, 143.0f, 0.14f, -205.6f, 143.6f, 3.6f, -205.0f, 0.84f, 0.88f, 0.92f, solid = true, castShadow = false, minLodLevel = 1)
        ctx.minimapRects.add(MinimapRect(102f, -246f, 166f, -212f, MinimapCategory.BUILDING_CIVIC))

        // 3. CENTRAL POLICE HEADQUARTERS (SW Civic Block: granite & glass + glowing blue civic band + entrance canopy + patrol lot)
        ctx.addLandmark("lm_police", "Central Police HQ", LandmarkType.POLICE, DistrictId.GOVERNMENT_CIVIC, 134f, -142f)
        ctx.addBox("pol_body", TextureType.CONCRETE_CIVIC, 104f, 0.14f, -166f, 158f, 14.0f, -130f, 0.72f, 0.76f, 0.84f, 8f, 3f, solid = true)
        ctx.addBox("pol_glass", TextureType.GLASS_COMMERCIAL, 114f, 3.8f, -130.1f, 148f, 12.2f, -129.6f, 0.52f, 0.72f, 0.94f, 4f, 2f, specular = 0.65f, castShadow = false)
        ctx.addBox("pol_canopy", TextureType.METAL_INDUSTRIAL, 122f, 3.5f, -130f, 140f, 4.0f, -126.5f, 0.24f, 0.34f, 0.48f, minLodLevel = 1)
        ctx.addBox("pol_stripe", TextureType.SOLID_WHITE, 103.8f, 12.6f, -166.2f, 158.2f, 13.6f, -129.8f, 0.16f, 0.48f, 0.96f, emissive = 0.85f, castShadow = false)
        ctx.addBox("pol_beacon", TextureType.SOLID_WHITE, 129f, 14.0f, -133f, 133f, 14.9f, -130.5f, 0.18f, 0.56f, 1.0f, emissive = 0.95f, castShadow = false, minLodLevel = 1)
        ctx.addBox("pol_lot", TextureType.PARKING_LOT, 104f, 0.14f, -126f, 158f, 0.16f, -100f, 0.86f, 0.86f, 0.90f, 6f, 4f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(104f, -166f, 158f, -130f, MinimapCategory.BUILDING_CIVIC))
        ctx.minimapRects.add(MinimapRect(104f, -126f, 158f, -100f, MinimapCategory.PARKING))

        // 4. FIRE STATION #1 (SE Civic Block: red brick + framed twin bays + hose tower + dispatch beacon)
        ctx.addLandmark("lm_fire_station", "Fire Station #1", LandmarkType.FIRE_STATION, DistrictId.GOVERNMENT_CIVIC, 226f, -146f)
        ctx.addBox("fire_body", TextureType.BRICK_RESIDENTIAL, 210f, 0.14f, -166f, 246f, 9.5f, -134f, 0.84f, 0.28f, 0.24f, 6f, 2f, solid = true)
        ctx.addBox("fire_tower", TextureType.BRICK_RESIDENTIAL, 236f, 9.5f, -164f, 244f, 16.5f, -156f, 0.78f, 0.26f, 0.22f, 2f, 2f, solid = true)
        ctx.addBox("fire_tower_cap", TextureType.METAL_INDUSTRIAL, 235.6f, 16.5f, -164.4f, 244.4f, 17.2f, -155.6f, 0.34f, 0.36f, 0.40f, castShadow = false, minLodLevel = 1)
        ctx.addBox("fire_bay_1", TextureType.METAL_INDUSTRIAL, 214f, 0.14f, -134.1f, 224f, 4.4f, -133.7f, 0.88f, 0.88f, 0.90f, castShadow = false)
        ctx.addBox("fire_bay_2", TextureType.METAL_INDUSTRIAL, 228f, 0.14f, -134.1f, 238f, 4.4f, -133.7f, 0.88f, 0.88f, 0.90f, castShadow = false)
        ctx.addBox("fire_stripe", TextureType.SOLID_WHITE, 209.8f, 8.6f, -166.2f, 246.2f, 9.4f, -133.8f, 0.96f, 0.72f, 0.16f, emissive = 0.70f, castShadow = false)
        ctx.minimapRects.add(MinimapRect(210f, -166f, 246f, -134f, MinimapCategory.BUILDING_CIVIC))

        // Public Civic Gardens with ornamental bushes & flower beds
        ctx.addBox("civ_garden", TextureType.GRASS, 210f, 0.14f, -124f, 266f, 0.17f, -96f, 0.88f, 0.96f, 0.86f, 8f, 5f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(210f, -124f, 266f, -96f, MinimapCategory.PARK))
        ctx.addBroadleafTree("civ_tree_1", 220f, 0.17f, -110f, 1.1f, 0)
        ctx.addBroadleafTree("civ_tree_2", 248f, 0.17f, -110f, 1.0f, 1)
        ctx.addFlowerBed("civ_flowers_1", 234f, 0.17f, -108f, 4.2f, 1.4f, 0.94f, 0.62f, 0.26f, minLod = 1)
        ctx.addBush("civ_bush_1", 215f, 0.17f, -100f, 1.0f, minLod = 1)
        ctx.addBush("civ_bush_2", 260f, 0.17f, -118f, 1.0f, minLod = 2)
        ctx.addStreetlight("civ_lamp_1", 180f, 0.14f, -145f, 1f, 0f, 0)
        ctx.addStreetlight("civ_lamp_2", 200f, 0.14f, -225f, -1f, 0f, 1)
    }

    // --- Reusable Varied Architectural Building Helpers ---

    private fun addSkyscraper(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        glassTint: Triple<Float, Float, Float>,
        accentGlow: Triple<Float, Float, Float>
    ) {
        val w = maxX - minX; val d = maxZ - minZ
        val cx = (minX + maxX) * 0.5f; val cz = (minZ + maxZ) * 0.5f
        // Granite podium + warm recessed lobby glazing
        ctx.addBox("${id}_podium", TextureType.CONCRETE_CIVIC, minX, 0.14f, minZ, maxX, 5.4f, maxZ, 0.42f, 0.46f, 0.54f, w / 4f, 1.5f, solid = true)
        ctx.addBox("${id}_lobby_glass", TextureType.GLASS_COMMERCIAL, cx - w * 0.24f, 0.16f, maxZ - 0.05f, cx + w * 0.24f, 4.4f, maxZ + 0.18f, 0.94f, 0.82f, 0.62f, 2f, 1f, emissive = 0.22f, specular = 0.7f, castShadow = false, minLodLevel = 1)
        // Lower tower body + architectural structural corner pilasters
        val midH = height * 0.68f
        ctx.addBox("${id}_lower", TextureType.GLASS_COMMERCIAL, minX + 0.8f, 5.4f, minZ + 0.8f, maxX - 0.8f, midH, maxZ - 0.8f, glassTint.first, glassTint.second, glassTint.third, w / 5f, (midH - 5f) / 4.5f, shininess = 56f, specular = 0.68f, solid = true)
        ctx.addBox("${id}_spandrel_mid", TextureType.METAL_INDUSTRIAL, minX + 0.5f, midH - 0.85f, minZ + 0.5f, maxX - 0.5f, midH + 0.2f, maxZ - 0.5f, 0.34f, 0.38f, 0.44f, castShadow = false, minLodLevel = 1)
        // Stepped upper tower setback + rooftop mechanical HVAC penthouses
        val inset = minOf(w, d) * 0.16f
        ctx.addBox("${id}_upper", TextureType.GLASS_COMMERCIAL, minX + inset, midH, minZ + inset, maxX - inset, height, maxZ - inset, glassTint.first * 1.05f, glassTint.second * 1.05f, glassTint.third * 1.05f, w / 6f, (height - midH) / 4.5f, shininess = 64f, specular = 0.72f, solid = true)
        ctx.addBox("${id}_crown", TextureType.SOLID_WHITE, minX + inset - 0.2f, height, minZ + inset - 0.2f, maxX - inset + 0.2f, height + 0.85f, maxZ - inset + 0.2f, accentGlow.first, accentGlow.second, accentGlow.third, emissive = 0.78f, castShadow = false)
        ctx.addBox("${id}_hvac", TextureType.METAL_INDUSTRIAL, cx - w * 0.16f, height + 0.85f, cz - d * 0.16f, cx + w * 0.16f, height + 2.9f, cz + d * 0.16f, 0.54f, 0.56f, 0.60f, castShadow = false, minLodLevel = 2)
        ctx.addMesh("${id}_spire", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(cx, height + 5.2f, cz), Vec3(0.45f, 8.2f, 0.45f), r = 0.84f, g = 0.88f, b = 0.94f, castShadow = false, minLodLevel = 1)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_COMMERCIAL))
    }

    private fun addCommercialTower(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        glassTint: Triple<Float, Float, Float>,
        accent: Triple<Float, Float, Float>
    ) {
        val w = maxX - minX; val d = maxZ - minZ
        ctx.addBox("${id}_podium", TextureType.CONCRETE_CIVIC, minX, 0.14f, minZ, maxX, 4.2f, maxZ, accent.first * 1.8f, accent.second * 1.8f, accent.third * 1.8f, w / 4f, 1.2f, solid = true)
        ctx.addBox("${id}_shaft", TextureType.GLASS_COMMERCIAL, minX + 0.4f, 4.2f, minZ + 0.4f, maxX - 0.4f, height, maxZ - 0.4f, glassTint.first, glassTint.second, glassTint.third, w / 5f, (height - 4f) / 4.5f, shininess = 48f, specular = 0.62f, solid = true)
        ctx.addBox("${id}_cornice", TextureType.SOLID_WHITE, minX - 0.15f, height, minZ - 0.15f, maxX + 0.15f, height + 0.55f, maxZ + 0.15f, accent.first, accent.second, accent.third)
        ctx.addBox("${id}_penthouse", TextureType.SIDEWALK, minX + w * 0.25f, height + 0.55f, minZ + d * 0.25f, maxX - w * 0.25f, height + 2.8f, maxZ - d * 0.25f, 0.62f, 0.64f, 0.68f, minLodLevel = 1)
        ctx.addBox("${id}_hvac_box", TextureType.METAL_INDUSTRIAL, minX + w * 0.32f, height + 2.8f, minZ + d * 0.34f, minX + w * 0.52f, height + 3.9f, minZ + d * 0.56f, 0.56f, 0.58f, 0.62f, castShadow = false, minLodLevel = 2)
        // Lobby entrance glass + cantilevered canopy + warm entrance sconce
        ctx.addBox("${id}_lobby", TextureType.GLASS_COMMERCIAL, minX + w * 0.28f, 0.16f, maxZ - 0.04f, maxX - w * 0.28f, 3.2f, maxZ + 0.14f, 0.92f, 0.80f, 0.58f, 2f, 1f, emissive = 0.24f, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_awning", TextureType.SOLID_WHITE, minX + w * 0.24f, 3.2f, maxZ, maxX - w * 0.24f, 3.55f, maxZ + 1.65f, 0.14f, 0.62f, 0.72f, minLodLevel = 1)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_COMMERCIAL))
    }

    private fun addApartmentBlock(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        tint: Triple<Float, Float, Float>
    ) {
        val w = maxX - minX; val d = maxZ - minZ
        ctx.addBox("${id}_body", TextureType.BRICK_RESIDENTIAL, minX, 0.14f, minZ, maxX, height, maxZ, tint.first, tint.second, tint.third, w / 4.2f, height / 3.4f, solid = true)
        ctx.addBox("${id}_roof_trim", TextureType.SIDEWALK, minX - 0.25f, height, minZ - 0.25f, maxX + 0.25f, height + 0.55f, maxZ + 0.25f, 0.88f, 0.84f, 0.78f)
        ctx.addBox("${id}_roof_bulkhead", TextureType.CONCRETE_CIVIC, minX + w * 0.35f, height + 0.55f, minZ + d * 0.35f, maxX - w * 0.35f, height + 2.2f, maxZ - d * 0.35f, 0.76f, 0.74f, 0.72f, castShadow = false, minLodLevel = 2)
        // Architectural multi-floor balconies with railing trim + warm lobby doorway
        ctx.addBox("${id}_balc_1", TextureType.CONCRETE_CIVIC, minX + w * 0.18f, 4.4f, maxZ, maxX - w * 0.18f, 4.75f, maxZ + 1.15f, 0.86f, 0.84f, 0.80f, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_rail_1", TextureType.METAL_INDUSTRIAL, minX + w * 0.18f, 4.75f, maxZ + 1.02f, maxX - w * 0.18f, 5.55f, maxZ + 1.15f, 0.24f, 0.26f, 0.30f, castShadow = false, minLodLevel = 2)
        if (height >= 10.5f) {
            ctx.addBox("${id}_balc_2", TextureType.CONCRETE_CIVIC, minX + w * 0.18f, 8.0f, maxZ, maxX - w * 0.18f, 8.35f, maxZ + 1.15f, 0.86f, 0.84f, 0.80f, castShadow = false, minLodLevel = 1)
            ctx.addBox("${id}_rail_2", TextureType.METAL_INDUSTRIAL, minX + w * 0.18f, 8.35f, maxZ + 1.02f, maxX - w * 0.18f, 9.15f, maxZ + 1.15f, 0.24f, 0.26f, 0.30f, castShadow = false, minLodLevel = 2)
        }
        val cx = (minX + maxX) * 0.5f
        ctx.addBox("${id}_door", TextureType.WOOD_BENCH, cx - 1.2f, 0.14f, maxZ - 0.04f, cx + 1.2f, 2.55f, maxZ + 0.12f, 0.42f, 0.28f, 0.20f, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_porch_lamp", TextureType.SOLID_WHITE, cx - 0.18f, 2.75f, maxZ + 0.02f, cx + 0.18f, 3.05f, maxZ + 0.22f, 1.0f, 0.84f, 0.48f, emissive = 0.85f, castShadow = false, minLodLevel = 2)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_RESIDENTIAL))
    }

    private fun addSuburbanHouse(
        ctx: WorldBuildContext,
        id: String,
        cx: Float, cz: Float,
        wall: Triple<Float, Float, Float>,
        roof: Triple<Float, Float, Float>,
        rotDeg: Float
    ) {
        val w = 11.5f; val d = 9.0f; val h = 4.6f
        val minX = cx - w * 0.5f; val maxX = cx + w * 0.5f
        val minZ = cz - d * 0.5f; val maxZ = cz + d * 0.5f
        ctx.addBox("${id}_body", TextureType.BRICK_RESIDENTIAL, minX, 0.16f, minZ, maxX, 0.16f + h, maxZ, wall.first, wall.second, wall.third, 2.5f, 1.4f, solid = true)
        ctx.addMesh("${id}_roof", MeshType.WEDGE_ROOF, TextureType.ROOF_TILE, Vec3(cx, 0.16f + h + 1.35f, cz), Vec3(w + 1.0f, 2.75f, d + 1.0f), rotationYDeg = rotDeg, r = roof.first, g = roof.second, b = roof.third, uvScaleX = 3f, uvScaleY = 2f)
        // Brick chimney + recessed wooden front door + warm porch lamp
        ctx.addBox("${id}_chimney", TextureType.BRICK_RESIDENTIAL, cx + 2.4f, 0.16f + h + 0.4f, cz - 1.6f, cx + 3.4f, 0.16f + h + 3.1f, cz - 0.6f, 0.62f, 0.34f, 0.28f, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_door", TextureType.WOOD_BENCH, cx - 0.75f, 0.45f, maxZ - 0.04f, cx + 0.75f, 2.55f, maxZ + 0.12f, 0.46f, 0.28f, 0.18f, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_lamp", TextureType.SOLID_WHITE, cx + 0.95f, 2.15f, maxZ + 0.02f, cx + 1.20f, 2.42f, maxZ + 0.20f, 1.0f, 0.86f, 0.52f, emissive = 0.85f, castShadow = false, minLodLevel = 2)
        // Front porch + driveway + garden hedge + low picket fence
        ctx.addBox("${id}_porch", TextureType.WOOD_BENCH, cx - 2.4f, 0.16f, maxZ, cx + 2.4f, 0.45f, maxZ + 2.0f, 0.76f, 0.58f, 0.42f, walkable = true, castShadow = false, minLodLevel = 1)
        ctx.addBox("${id}_drive", TextureType.SIDEWALK, maxX - 3.6f, 0.16f, maxZ, maxX + 0.6f, 0.19f, maxZ + 6.5f, 0.78f, 0.78f, 0.80f, walkable = true, castShadow = false, minLodLevel = 1)
        ctx.addBush("${id}_hedge", minX + 1.4f, 0.16f, maxZ + 1.1f, 0.68f, minLod = 2)
        ctx.addBox("${id}_fence", TextureType.WOOD_BENCH, minX - 2.2f, 0.16f, minZ - 2.0f, maxX + 2.2f, 1.15f, minZ - 1.75f, 0.92f, 0.90f, 0.86f, solid = true, castShadow = false, minLodLevel = 2)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_RESIDENTIAL))
    }

    private fun addShopBuilding(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        wallTint: Triple<Float, Float, Float>,
        awningTint: Triple<Float, Float, Float>
    ) {
        val w = maxX - minX; val d = maxZ - minZ
        ctx.addBox("${id}_body", TextureType.STUCCO_SHOP, minX, 0.14f, minZ, maxX, height, maxZ, wallTint.first, wallTint.second, wallTint.third, w / 4f, height / 3.5f, solid = true)
        ctx.addBox("${id}_parapet", TextureType.CONCRETE_CIVIC, minX - 0.15f, height, minZ - 0.15f, maxX + 0.15f, height + 0.45f, maxZ + 0.15f, wallTint.first * 0.85f, wallTint.second * 0.85f, wallTint.third * 0.85f, castShadow = false)
        ctx.addBox("${id}_awning", TextureType.SOLID_WHITE, minX - 1.25f, 3.05f, minZ + 0.8f, minX, 3.55f, maxZ - 0.8f, awningTint.first, awningTint.second, awningTint.third)
        ctx.addBox("${id}_sign", TextureType.SOLID_WHITE, minX - 0.18f, 3.85f, minZ + 1.8f, minX + 0.05f, 4.70f, maxZ - 1.8f, awningTint.first * 0.95f, awningTint.second * 0.95f, awningTint.third * 0.95f, emissive = 0.55f, minLodLevel = 1)
        ctx.addBox("${id}_ac", TextureType.METAL_INDUSTRIAL, minX + w * 0.35f, height + 0.45f, minZ + d * 0.35f, minX + w * 0.65f, height + 1.35f, minZ + d * 0.65f, 0.62f, 0.64f, 0.68f, castShadow = false, minLodLevel = 2)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_SHOP))
    }
}
