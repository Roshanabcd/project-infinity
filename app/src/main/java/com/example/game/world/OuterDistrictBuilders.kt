package com.example.game.world

import com.example.game.math.Vec3

/**
 * Builds the 4 outer environmental & infrastructure districts of the 600m x 600m world:
 * - District 4: Industrial District (warehouses, factories, containers, cranes, loading docks, truck yards)
 * - District 5: Coastal Waterfront (beach, boardwalk, palms, pier, marina, beach shops, restaurants)
 * - District 7: Countryside & Natural Environment (hills, pine/oak forests, rocks, village cottages, scenic viewpoint)
 * - District 8: Transportation District (highway loop, ramps, overpass, fuel station, bus terminal, dealership)
 * Plus safe outer perimeter boundaries around the 600m x 600m world.
 */
object OuterDistrictBuilders {

    // =========================================================================
    // DISTRICT 4 — INDUSTRIAL DISTRICT (X in [+100..+300], Z in [+100..+300])
    // =========================================================================
    fun buildIndustrialDistrict(ctx: WorldBuildContext) {
        ctx.addLandmark("lm_industrial", "Harbor Industrial Yard", LandmarkType.INDUSTRIAL, DistrictId.INDUSTRIAL_DISTRICT, 224f, 188f)
        // Concrete industrial yard aprons
        ctx.addBox("ind_yard_e", TextureType.PARKING_LOT, 202f, 0f, 140f, 286f, 0.12f, 284f, 0.74f, 0.74f, 0.76f, 16f, 24f, walkable = true, castShadow = false)
        ctx.addBox("ind_yard_w", TextureType.PARKING_LOT, 108f, 0f, 140f, 178f, 0.12f, 284f, 0.76f, 0.76f, 0.78f, 14f, 24f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(202f, 140f, 284f, 284f, MinimapCategory.PARKING))

        // Large Sawtooth-Roof Factories with Smokestacks
        addWarehouse(ctx, "ind_factory_1", 214f, 148f, 272f, 182f, 11.5f, Triple(0.58f, 0.62f, 0.66f), hasStacks = true)
        addWarehouse(ctx, "ind_warehouse_1", 214f, 196f, 274f, 224f, 9.8f, Triple(0.68f, 0.64f, 0.56f), hasStacks = false)
        addWarehouse(ctx, "ind_warehouse_2", 118f, 148f, 168f, 180f, 10.2f, Triple(0.54f, 0.60f, 0.68f), hasStacks = true)

        // Industrial Storage Silos
        listOf(124f to 198f, 136f to 198f, 148f to 198f).forEachIndexed { i, (sx, sz) ->
            ctx.addMesh("ind_silo_$i", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(sx, 6.2f, sz), Vec3(8.5f, 12.2f, 8.5f), r = 0.78f, g = 0.80f, b = 0.82f, solid = true, shininess = 40f, specular = 0.5f)
            ctx.minimapRects.add(MinimapRect(sx - 4.2f, sz - 4.2f, sx + 4.2f, sz + 4.2f, MinimapCategory.BUILDING_INDUSTRIAL))
        }

        // Colorful Stacked Shipping Containers (Storage Yard)
        val containerColors = listOf(
            Triple(0.76f, 0.24f, 0.20f),
            Triple(0.18f, 0.44f, 0.72f),
            Triple(0.84f, 0.56f, 0.16f),
            Triple(0.18f, 0.58f, 0.52f)
        )
        val containerRows = listOf(244f, 254f, 266f)
        containerRows.forEachIndexed { rIdx, cz ->
            for (c in 0..3) {
                val cx = 212f + c * 15f
                val col = containerColors[(rIdx + c) % containerColors.size]
                ctx.addBox("cont_${rIdx}_${c}_bot", TextureType.CONTAINER, cx, 0.12f, cz, cx + 11.5f, 3.0f, cz + 3.2f, col.first, col.second, col.third, 2f, 1f, solid = true)
                if ((rIdx + c) % 2 == 0) {
                    val topCol = containerColors[(rIdx + c + 1) % containerColors.size]
                    ctx.addBox("cont_${rIdx}_${c}_top", TextureType.CONTAINER, cx + 0.2f, 3.0f, cz, cx + 11.3f, 5.8f, cz + 3.2f, topCol.first, topCol.second, topCol.third, 2f, 1f, solid = true, minLodLevel = 1)
                }
            }
        }
        // Overhead Gantry Crane Frame spanning container yard
        ctx.addBox("crane_leg_w", TextureType.METAL_INDUSTRIAL, 208f, 0.12f, 242f, 209.6f, 14.5f, 244f, 0.90f, 0.66f, 0.16f, solid = true)
        ctx.addBox("crane_leg_e", TextureType.METAL_INDUSTRIAL, 272f, 0.12f, 242f, 273.6f, 14.5f, 244f, 0.90f, 0.66f, 0.16f, solid = true)
        ctx.addBox("crane_beam", TextureType.METAL_INDUSTRIAL, 207f, 13.8f, 241.8f, 275f, 15.2f, 244.4f, 0.92f, 0.68f, 0.18f)

        // Truck Parking Bays + Loading Docks
        for (b in 0..4) {
            val zBay = 244f + b * 7.5f
            ctx.addBox("truck_bay_$b", TextureType.ROAD_MARKING, 122f, 0.12f, zBay, 148f, 0.15f, zBay + 0.18f, 0.92f, 0.78f, 0.20f, castShadow = false, minLodLevel = 1)
        }
        ctx.addStreetlight("ind_lamp_1", 198f, 0.12f, 165f, -1f, 0f, 0)
        ctx.addStreetlight("ind_lamp_2", 198f, 0.12f, 215f, -1f, 0f, 1)
    }

    private fun addWarehouse(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        tint: Triple<Float, Float, Float>,
        hasStacks: Boolean
    ) {
        val w = maxX - minX; val d = maxZ - minZ
        val cx = (minX + maxX) * 0.5f; val cz = (minZ + maxZ) * 0.5f
        ctx.addBox("${id}_body", TextureType.METAL_INDUSTRIAL, minX, 0.12f, minZ, maxX, height, maxZ, tint.first, tint.second, tint.third, w / 5f, height / 4f, solid = true)
        ctx.addMesh("${id}_roof", MeshType.WEDGE_ROOF, TextureType.METAL_INDUSTRIAL, Vec3(cx, height + 1.6f, cz), Vec3(w + 0.6f, 3.2f, d + 0.6f), r = tint.first * 0.82f, g = tint.second * 0.82f, b = tint.third * 0.84f)
        // Raised Loading Dock platform + recessed industrial roll-up bay doors & overhead conduit pipe
        ctx.addBox("${id}_dock", TextureType.CONCRETE_CIVIC, minX + 4f, 0.12f, maxZ, maxX - 4f, 1.05f, maxZ + 3.2f, 0.74f, 0.74f, 0.72f, solid = true, walkable = true)
        val bayCount = ((w - 14f) / 11f).toInt().coerceIn(2, 4)
        for (b in 0 until bayCount) {
            val bx = minX + 8f + b * ((w - 16f) / bayCount.coerceAtLeast(1))
            ctx.addBox("${id}_bay_$b", TextureType.METAL_INDUSTRIAL, bx, 1.05f, maxZ - 0.05f, bx + 4.8f, 4.6f, maxZ + 0.14f, 0.36f, 0.38f, 0.42f, castShadow = false, minLodLevel = 1)
            ctx.addBox("${id}_bay_stripe_$b", TextureType.SOLID_WHITE, bx - 0.15f, 4.6f, maxZ, bx + 4.95f, 4.95f, maxZ + 0.20f, 0.92f, 0.72f, 0.16f, castShadow = false, minLodLevel = 2)
        }
        ctx.addMesh("${id}_pipe", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(cx, height - 1.2f, maxZ + 0.45f), Vec3(0.45f, w * 0.78f, 0.45f), rotationYDeg = 90f, r = 0.68f, g = 0.70f, b = 0.74f, castShadow = false, minLodLevel = 2)
        if (hasStacks) {
            ctx.addMesh("${id}_stack1", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(minX + 6f, height + 6.0f, minZ + 6f), Vec3(2.2f, 12.0f, 2.2f), r = 0.48f, g = 0.48f, b = 0.52f)
            ctx.addMesh("${id}_stack2", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(minX + 11f, height + 5.2f, minZ + 6f), Vec3(2.0f, 10.4f, 2.0f), r = 0.52f, g = 0.44f, b = 0.42f, minLodLevel = 1)
        }
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_INDUSTRIAL))
    }

    // =========================================================================
    // DISTRICT 5 — COASTAL WATERFRONT (X in [-300..+100], Z in [+100..+300])
    // =========================================================================
    fun buildCoastalWaterfront(ctx: WorldBuildContext) {
        ctx.addLandmark("lm_beach", "Infinity Golden Beach", LandmarkType.BEACH, DistrictId.COASTAL_WATERFRONT, -140f, 178f)
        ctx.addLandmark("lm_marina", "Sunset Marina & Pier", LandmarkType.MARINA, DistrictId.COASTAL_WATERFRONT, 18f, 186f)

        // Minimap sand beach & ocean water footprints
        ctx.minimapRects.add(MinimapRect(-296f, 150f, 96f, 202f, MinimapCategory.SAND))
        ctx.minimapRects.add(MinimapRect(-296f, 200f, 104f, 296f, MinimapCategory.WATER))
        ctx.minimapRects.add(MinimapRect(-6f, 114f, 42f, 205f, MinimapCategory.WATER))

        // Timber Coastal Boardwalk Promenade along Z = 144..152 (west & east of marina channel)
        ctx.addBox("boardwalk_west", TextureType.WOOD_BENCH, -284f, 0.04f, 142f, -10f, 0.22f, 152f, 0.84f, 0.68f, 0.48f, 38f, 2f, walkable = true, castShadow = false)
        ctx.addBox("boardwalk_east", TextureType.WOOD_BENCH, 46f, 0.04f, 142f, 96f, 0.22f, 152f, 0.84f, 0.68f, 0.48f, 10f, 2f, walkable = true, castShadow = false)

        // Walkable Wooden Fishing & Marina Pier extending South into Infinity Bay (X in [-54..-42], Z in [150..236])
        ctx.addBox("marina_pier_deck", TextureType.WOOD_BENCH, -54f, 0.25f, 150f, -42f, 0.62f, 236f, 0.78f, 0.60f, 0.40f, 2f, 16f, walkable = true, castShadow = true)
        // Pier wooden safety railings + pilings
        ctx.addBox("pier_rail_w", TextureType.WOOD_BENCH, -54f, 0.62f, 152f, -53.6f, 1.55f, 236f, 0.64f, 0.48f, 0.32f, solid = true, castShadow = false)
        ctx.addBox("pier_rail_e", TextureType.WOOD_BENCH, -42.4f, 0.62f, 152f, -42f, 1.55f, 236f, 0.64f, 0.48f, 0.32f, solid = true, castShadow = false)
        ctx.addBox("pier_rail_end", TextureType.WOOD_BENCH, -54f, 0.62f, 235.6f, -42f, 1.55f, 236f, 0.64f, 0.48f, 0.32f, solid = true, castShadow = false)
        for (pz in listOf(164f, 184f, 204f, 224f, 234f)) {
            ctx.addMesh("pier_piling_w_$pz", MeshType.CYLINDER, TextureType.BARK, Vec3(-53.5f, -0.8f, pz), Vec3(0.45f, 3.2f, 0.45f), r = 0.46f, g = 0.34f, b = 0.24f, minLodLevel = 1)
            ctx.addMesh("pier_piling_e_$pz", MeshType.CYLINDER, TextureType.BARK, Vec3(-42.5f, -0.8f, pz), Vec3(0.45f, 3.2f, 0.45f), r = 0.46f, g = 0.34f, b = 0.24f, minLodLevel = 1)
        }
        ctx.addStreetlight("pier_lamp_end", -48f, 0.62f, 232f, 0f, -1f, 0)

        // Marina Boat Slips & Timber Docks inside Sunset Marina Basin
        ctx.addBox("marina_dock_main", TextureType.WOOD_BENCH, -8f, -0.15f, 146f, -3f, 0.25f, 198f, 0.80f, 0.64f, 0.44f, walkable = true)
        ctx.addBox("marina_dock_east", TextureType.WOOD_BENCH, 38f, -0.15f, 146f, 43f, 0.25f, 198f, 0.80f, 0.64f, 0.44f, walkable = true)
        for (s in 0..3) {
            val fz = 156f + s * 11f
            ctx.addBox("marina_finger_w_$s", TextureType.WOOD_BENCH, -3f, -0.15f, fz, 7.5f, 0.22f, fz + 2.0f, 0.78f, 0.62f, 0.42f, walkable = true, minLodLevel = 1)
            ctx.addBox("marina_finger_e_$s", TextureType.WOOD_BENCH, 28f, -0.15f, fz, 38f, 0.22f, fz + 2.0f, 0.78f, 0.62f, 0.42f, walkable = true, minLodLevel = 1)
        }

        // Beachside Shops, Surf Shack & Waterfront Restaurants
        addWaterfrontBuilding(ctx, "coast_rest_marina", 52f, 142f, 84f, 160f, 6.2f, Triple(0.95f, 0.90f, 0.82f), Triple(0.14f, 0.66f, 0.84f))
        addWaterfrontBuilding(ctx, "coast_surf_shop", -102f, 138f, -76f, 150f, 5.2f, Triple(0.96f, 0.86f, 0.64f), Triple(0.92f, 0.42f, 0.24f))
        addWaterfrontBuilding(ctx, "coast_bistro", -168f, 138f, -134f, 150f, 6.0f, Triple(0.90f, 0.94f, 0.96f), Triple(0.18f, 0.72f, 0.56f))
        addWaterfrontBuilding(ctx, "coast_icecream", -232f, 138f, -206f, 148f, 4.8f, Triple(0.96f, 0.82f, 0.84f), Triple(0.92f, 0.38f, 0.56f))

        // Tropical Palm Trees & coastal dune grass lining the Golden Beach
        val palmXs = listOf(-266f, -244f, -200f, -176f, -124f, -110f, -68f, -32f, -16f, 56f, 88f)
        palmXs.forEachIndexed { idx, px ->
            val pz = if (idx % 2 == 0) 156f else 164f
            val gy = ctx.terrain.sampleBaseTerrainHeight(px, pz)
            ctx.addPalmTree("coast_palm_$idx", px, gy, pz, 0.95f + (idx % 3) * 0.12f, idx % 2)
            ctx.addGrassClump("coast_dune_$idx", px + 2.4f, gy, pz - 1.8f, 1.05f, minLod = 2)
        }

        // Colorful Beach Cabanas & Lifeguard Tower
        ctx.addBox("lifeguard_base", TextureType.WOOD_BENCH, -142f, -0.3f, 174f, -138f, 2.2f, 178f, 0.86f, 0.70f, 0.48f, solid = true)
        ctx.addBox("lifeguard_hut", TextureType.SOLID_WHITE, -142.2f, 2.2f, 173.8f, -137.8f, 4.4f, 178.2f, 0.92f, 0.24f, 0.22f, solid = true)
        listOf(-190f, -158f, -118f, -86f).forEachIndexed { i, ux ->
            val gy = ctx.terrain.sampleBaseTerrainHeight(ux, 174f)
            ctx.addMesh("beach_umbrella_$i", MeshType.CONE, TextureType.SOLID_WHITE, Vec3(ux, gy + 2.1f, 174f), Vec3(2.8f, 0.9f, 2.8f), r = if (i % 2 == 0) 0.96f else 0.18f, g = if (i % 2 == 0) 0.58f else 0.72f, b = if (i % 2 == 0) 0.18f else 0.92f, minLodLevel = 1)
        }
    }

    private fun addWaterfrontBuilding(
        ctx: WorldBuildContext,
        id: String,
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        height: Float,
        wall: Triple<Float, Float, Float>,
        awning: Triple<Float, Float, Float>
    ) {
        val cx = (minX + maxX) * 0.5f; val cz = (minZ + maxZ) * 0.5f
        val w = maxX - minX; val d = maxZ - minZ
        ctx.addBox("${id}_body", TextureType.STUCCO_SHOP, minX, 0.14f, minZ, maxX, height, maxZ, wall.first, wall.second, wall.third, w / 4f, height / 3.5f, solid = true)
        ctx.addMesh("${id}_roof", MeshType.WEDGE_ROOF, TextureType.ROOF_TILE, Vec3(cx, height + 1.1f, cz), Vec3(w + 0.8f, 2.2f, d + 0.8f), r = awning.first, g = awning.second, b = awning.third)
        ctx.addBox("${id}_patio", TextureType.WOOD_BENCH, minX, 0.14f, maxZ, maxX, 0.26f, maxZ + 4.5f, 0.82f, 0.64f, 0.44f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, MinimapCategory.BUILDING_SHOP))
    }

    // =========================================================================
    // DISTRICT 7 — COUNTRYSIDE & NATURAL ENVIRONMENT (X in [-300..-100], Z in [-300..-100])
    // Grounded dynamically on TerrainSystem rolling hills & scenic summit!
    // =========================================================================
    fun buildCountryside(ctx: WorldBuildContext) {
        ctx.minimapRects.add(MinimapRect(-296f, -296f, -104f, -104f, MinimapCategory.PARK))
        ctx.addLandmark("lm_overlook", "Pinecrest Scenic Overlook", LandmarkType.VIEWPOINT, DistrictId.COUNTRYSIDE_HILLS, -240f, -240f)

        // Scenic Overlook Wooden Observation Deck at Hilltop (-240, -240)
        val peakY = ctx.terrain.sampleBaseTerrainHeight(-240f, -240f)
        ctx.addBox("overlook_deck", TextureType.WOOD_BENCH, -252f, peakY - 1.2f, -252f, -228f, peakY + 0.25f, -228f, 0.74f, 0.54f, 0.34f, 6f, 6f, walkable = true)
        // Observation rail & brass viewpoint telescope
        ctx.addBox("overlook_rail_e", TextureType.WOOD_BENCH, -228.3f, peakY + 0.25f, -251f, -228f, peakY + 1.25f, -229f, 0.62f, 0.44f, 0.26f, solid = true)
        ctx.addBox("overlook_rail_s", TextureType.WOOD_BENCH, -251f, peakY + 0.25f, -228.3f, -229f, peakY + 1.25f, -228f, 0.62f, 0.44f, 0.26f, solid = true)
        ctx.addMesh("overlook_scope", MeshType.CYLINDER, TextureType.METAL_INDUSTRIAL, Vec3(-230f, peakY + 1.15f, -230f), Vec3(0.28f, 1.6f, 0.28f), r = 0.88f, g = 0.72f, b = 0.26f, solid = true)

        // Small Rural Village Cottages nestled near (-165, -165) & (-215, -155)
        val cottages = listOf(
            Triple(-162f, -152f, 0f),
            Triple(-138f, -162f, 90f),
            Triple(-214f, -158f, 0f),
            Triple(-156f, -224f, 90f)
        )
        cottages.forEachIndexed { idx, (vx, vz, rot) ->
            val gy = ctx.terrain.sampleBaseTerrainHeight(vx, vz)
            ctx.addBox("cottage_${idx}_found", TextureType.ROCK, vx - 5.2f, gy - 2.2f, vz - 4.2f, vx + 5.2f, gy + 0.3f, vz + 4.2f, 0.64f, 0.62f, 0.58f, solid = true)
            ctx.addBox("cottage_${idx}_wall", TextureType.WOOD_BENCH, vx - 5.0f, gy + 0.3f, vz - 4.0f, vx + 5.0f, gy + 4.0f, vz + 4.0f, 0.78f, 0.62f, 0.44f, 2f, 1f, solid = true)
            ctx.addMesh("cottage_${idx}_roof", MeshType.WEDGE_ROOF, TextureType.ROOF_TILE, Vec3(vx, gy + 5.2f, vz), Vec3(10.8f, 2.5f, 8.8f), rotationYDeg = rot, r = 0.44f, g = 0.26f, b = 0.20f)
            ctx.addBox("cottage_${idx}_chimney", TextureType.ROCK, vx + 2.0f, gy + 4.4f, vz - 1.5f, vx + 3.0f, gy + 7.1f, vz - 0.5f, 0.58f, 0.56f, 0.54f, castShadow = false, minLodLevel = 1)
            ctx.addBox("cottage_${idx}_lamp", TextureType.SOLID_WHITE, vx, gy + 2.4f, vz + 4.02f, vx + 0.35f, gy + 2.75f, vz + 4.25f, 1.0f, 0.84f, 0.48f, emissive = 0.85f, castShadow = false, minLodLevel = 2)
            ctx.minimapRects.add(MinimapRect(vx - 5f, vz - 4f, vx + 5f, vz + 4f, MinimapCategory.BUILDING_RESIDENTIAL))
        }

        // Pine & Broadleaf Forest Groves + undergrowth bushes & meadow grass across the Hills
        val forestCoords = listOf(
            -120f to -125f, -134f to -135f, -148f to -122f, -172f to -126f, -206f to -126f, -236f to -128f, -264f to -134f,
            -124f to -182f, -145f to -196f, -175f to -205f, -208f to -212f, -266f to -178f, -274f to -210f,
            -128f to -236f, -144f to -258f, -176f to -262f, -206f to -264f, -268f to -256f, -278f to -276f,
            -224f to -192f, -256f to -198f, -184f to -142f, -118f to -264f, -164f to -278f
        )
        forestCoords.forEachIndexed { idx, (tx, tz) ->
            val gy = ctx.terrain.sampleBaseTerrainHeight(tx, tz)
            val sc = 1.0f + (idx % 4) * 0.18f
            val lod = if (idx % 3 == 0) 0 else 1
            if (idx % 3 != 2) ctx.addPineTree("forest_pine_$idx", tx, gy, tz, sc, lod)
            else ctx.addBroadleafTree("forest_oak_$idx", tx, gy, tz, sc, lod)
            if (idx % 2 == 0) {
                ctx.addBush("forest_bush_$idx", tx + 3.2f, gy, tz + 2.4f, 0.95f, minLod = 1)
            } else {
                ctx.addGrassClump("forest_grass_$idx", tx - 2.6f, gy, tz + 2.0f, 1.15f, minLod = 2)
            }
        }

        // Granite Boulders & Natural Rock Outcrops
        val rocks = listOf(-222f to -228f, -258f to -236f, -204f to -174f, -148f to -210f, -264f to -156f, -176f to -240f)
        rocks.forEachIndexed { idx, (rx, rz) ->
            val gy = ctx.terrain.sampleBaseTerrainHeight(rx, rz)
            val s = 2.6f + (idx % 3) * 1.1f
            ctx.addMesh("rock_$idx", MeshType.SPHERE_CANOPY, TextureType.ROCK, Vec3(rx, gy + s * 0.25f, rz), Vec3(s * 1.3f, s * 0.78f, s), r = 0.62f, g = 0.60f, b = 0.58f, solid = true, minLodLevel = idx % 2)
        }
    }

    // =========================================================================
    // DISTRICT 8 — TRANSPORTATION DISTRICT (X in [+100..+300], Z in [-100..+100])
    // =========================================================================
    fun buildTransportationDistrict(ctx: WorldBuildContext) {
        val quads = listOf(
            Triple("tr_nw", 92f to 176f, -70f to -10f),
            Triple("tr_sw", 92f to 176f, 10f to 70f),
            Triple("tr_ne", 206f to 282f, -70f to -10f),
            Triple("tr_se", 206f to 282f, 10f to 70f)
        )
        for ((id, xr, zr) in quads) {
            ctx.addBox(id, TextureType.SIDEWALK, xr.first, 0f, zr.first, xr.second, 0.14f, zr.second, 0.84f, 0.84f, 0.82f, 14f, 12f, walkable = true, castShadow = false)
        }

        // 1. INFINITY FUEL STATION (NW Transit Quad: glowing green/amber canopy + 4 fuel islands + mini-mart)
        ctx.addLandmark("lm_fuel", "Infinity Fuel Station", LandmarkType.FUEL_STATION, DistrictId.TRANSPORTATION_HUB, 134f, -38f)
        ctx.addBox("fuel_apron", TextureType.PARKING_LOT, 104f, 0.14f, -60f, 164f, 0.16f, -16f, 0.84f, 0.85f, 0.88f, 8f, 6f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(104f, -60f, 164f, -16f, MinimapCategory.PARKING))
        ctx.addBox("fuel_canopy", TextureType.SOLID_WHITE, 114f, 4.6f, -44f, 148f, 5.4f, -24f, 0.14f, 0.72f, 0.42f, emissive = 0.25f)
        ctx.addBox("fuel_canopy_trim", TextureType.SOLID_WHITE, 113.8f, 5.2f, -44.2f, 148.2f, 5.6f, -23.8f, 0.96f, 0.78f, 0.18f, emissive = 0.65f, castShadow = false)
        // Canopy columns & fuel pump islands
        for (px in listOf(122f, 140f)) {
            ctx.addBox("fuel_col_$px", TextureType.METAL_INDUSTRIAL, px - 0.35f, 0.16f, -34.4f, px + 0.35f, 4.6f, -33.6f, 0.84f, 0.84f, 0.86f, solid = true)
            ctx.addBox("fuel_pump_n_$px", TextureType.SOLID_WHITE, px - 0.6f, 0.16f, -38.5f, px + 0.6f, 1.9f, -36.5f, 0.90f, 0.92f, 0.94f, solid = true)
            ctx.addBox("fuel_pump_s_$px", TextureType.SOLID_WHITE, px - 0.6f, 0.16f, -31.5f, px + 0.6f, 1.9f, -29.5f, 0.90f, 0.92f, 0.94f, solid = true)
        }
        ctx.addBox("fuel_mart", TextureType.STUCCO_SHOP, 116f, 0.16f, -58f, 152f, 4.8f, -48f, 0.92f, 0.92f, 0.90f, 5f, 1.5f, solid = true)
        ctx.minimapRects.add(MinimapRect(116f, -58f, 152f, -48f, MinimapCategory.BUILDING_SHOP))

        // 2. CENTRAL BUS TERMINAL (NE Transit Quad: vaulted transit hall + boarding bays + commuter lot)
        ctx.addLandmark("lm_bus_terminal", "Central Bus Terminal", LandmarkType.BUS_TERMINAL, DistrictId.TRANSPORTATION_HUB, 242f, -40f)
        ctx.addBox("bus_hall", TextureType.GLASS_COMMERCIAL, 218f, 0.14f, -64f, 272f, 8.6f, -44f, 0.66f, 0.84f, 0.94f, 8f, 2f, solid = true)
        ctx.addMesh("bus_hall_roof", MeshType.WEDGE_ROOF, TextureType.METAL_INDUSTRIAL, Vec3(245f, 10.2f, -54f), Vec3(56f, 3.2f, 22f), r = 0.24f, g = 0.48f, b = 0.68f)
        ctx.addBox("bus_canopy", TextureType.METAL_INDUSTRIAL, 218f, 4.2f, -44f, 272f, 4.7f, -28f, 0.22f, 0.64f, 0.82f)
        for (bay in 0..3) {
            val bx = 224f + bay * 14f
            ctx.addBox("bus_platform_$bay", TextureType.SIDEWALK, bx, 0.14f, -42f, bx + 4f, 0.34f, -22f, 0.86f, 0.86f, 0.82f, walkable = true)
        }
        ctx.minimapRects.add(MinimapRect(218f, -64f, 272f, -44f, MinimapCategory.BUILDING_COMMERCIAL))

        // 3. APEX VEHICLE DEALERSHIP (SW Transit Quad: sleek modern glass showroom + paved display apron)
        ctx.addLandmark("lm_dealership", "Apex Auto Dealership", LandmarkType.DEALERSHIP, DistrictId.TRANSPORTATION_HUB, 134f, 40f)
        ctx.addBox("dealer_lot", TextureType.PARKING_LOT, 104f, 0.14f, 16f, 166f, 0.16f, 62f, 0.82f, 0.84f, 0.88f, 8f, 6f, walkable = true, castShadow = false)
        ctx.addBox("dealer_showroom", TextureType.GLASS_COMMERCIAL, 114f, 0.16f, 36f, 158f, 8.2f, 58f, 0.72f, 0.88f, 0.98f, 7f, 2f, shininess = 64f, specular = 0.7f, solid = true)
        ctx.addBox("dealer_fascia", TextureType.SOLID_WHITE, 113.5f, 7.6f, 35.5f, 158.5f, 8.8f, 58.5f, 0.58f, 0.26f, 0.88f, emissive = 0.55f)
        ctx.minimapRects.add(MinimapRect(114f, 36f, 158f, 58f, MinimapCategory.BUILDING_COMMERCIAL))

        // 4. SE Transit Commuter Parking & Overhead Highway Direction Gantry
        ctx.addBox("transit_commuter_lot", TextureType.PARKING_LOT, 214f, 0.14f, 18f, 274f, 0.16f, 62f, 0.84f, 0.84f, 0.88f, 8f, 6f, walkable = true, castShadow = false)
        ctx.minimapRects.add(MinimapRect(214f, 18f, 274f, 62f, MinimapCategory.PARKING))
        // Highway Direction Sign Gantry across East Expressway (X = 180..200, Z = -64)
        ctx.addBox("gantry_l", TextureType.METAL_INDUSTRIAL, 179.5f, 0.14f, -64.4f, 180.3f, 7.4f, -63.6f, 0.76f, 0.78f, 0.82f, solid = true)
        ctx.addBox("gantry_r", TextureType.METAL_INDUSTRIAL, 199.7f, 0.14f, -64.4f, 200.5f, 7.4f, -63.6f, 0.76f, 0.78f, 0.82f, solid = true)
        ctx.addBox("gantry_sign", TextureType.SOLID_WHITE, 180f, 5.6f, -64.3f, 200f, 7.2f, -63.7f, 0.12f, 0.52f, 0.32f, emissive = 0.22f)

        ctx.addStreetlight("tr_lamp_1", 136f, 0.14f, 9.2f, 0f, -1f, 0)
        ctx.addStreetlight("tr_lamp_2", 242f, 0.14f, -9.2f, 0f, 1f, 1)
    }

    // =========================================================================
    // SAFE WORLD PERIMETER BOUNDARIES (600m x 600m: X, Z in [-296..+296])
    // =========================================================================
    fun buildWorldPerimeterBoundaries(ctx: WorldBuildContext, halfExtent: Float) {
        val b = halfExtent
        val wallH = 2.4f
        val thick = 2.0f
        // North boundary (Downtown + Civic urban concrete barrier; Countryside wooden ridge fence)
        ctx.addBox("bound_n_urban", TextureType.CONCRETE_CIVIC, -104f, 0f, -b - thick, b + thick, wallH, -b, 0.48f, 0.50f, 0.56f, 40f, 1f, solid = true)
        // East boundary (Civic, Transit, Industrial concrete seawall)
        ctx.addBox("bound_e", TextureType.CONCRETE_CIVIC, b, 0f, -b, b + thick, wallH, b, 0.48f, 0.50f, 0.56f, 60f, 1f, solid = true)
        // West boundary (Residential concrete wall + Coastal timber barrier)
        ctx.addBox("bound_w_urban", TextureType.CONCRETE_CIVIC, -b - thick, 0f, -104f, -b, wallH, 160f, 0.48f, 0.50f, 0.56f, 32f, 1f, solid = true)
        // South Industrial Seawall (East of Waterfront ocean)
        ctx.addBox("bound_s_ind", TextureType.CONCRETE_CIVIC, 104f, 0f, b, b + thick, wallH, b + thick, 0.48f, 0.50f, 0.56f, 24f, 1f, solid = true)
    }
}
