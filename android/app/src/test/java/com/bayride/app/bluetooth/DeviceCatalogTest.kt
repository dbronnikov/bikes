package com.bayride.app.bluetooth

import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TacxRoadSurfacePattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class DeviceCatalogTest {

    @Test
    fun catalogHas323UniqueProfiles86BrandsAnd8Categories() {
        val profiles = DeviceCatalog.allProfiles
        assertEquals(323, profiles.size)
        assertEquals(profiles.size, profiles.map { it.id }.toSet().size)

        val uniqueBrands = profiles.map { it.brand }.toSet()
        assertEquals(86, uniqueBrands.size)
        assertEquals(8, DeviceCategory.entries.size)

        assertTrue(DeviceCatalog.profiles(DeviceCategory.smartBike).size >= 30)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.smartTrainer).size >= 50)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.classicTrainer).size >= 12)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.powerMeter).size >= 32)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.speedCadence).size >= 18)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.heartRateMonitor).size >= 35)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.bikeComputer).size >= 45)
        assertTrue(DeviceCatalog.profiles(DeviceCategory.accessory).size >= 22)

        assertNotNull(DeviceCatalog.profile("wahoo_kickr_bike_pro"))
        assertNotNull(DeviceCatalog.profile("keiser_m3i"))
        assertNotNull(DeviceCatalog.profile("tacx_neo_2t"))
    }

    @Test
    fun manufacturerIdConsistency() {
        assertEquals(1, DeviceCatalog.fitManufacturerId("Garmin"))
        assertEquals(32, DeviceCatalog.fitManufacturerId("Wahoo"))
        assertEquals(89, DeviceCatalog.fitManufacturerId("Tacx"))
        assertEquals(89, DeviceCatalog.fitManufacturerId("Garmin Tacx"))
        assertEquals(51, DeviceCatalog.fitManufacturerId("4iiii"))
        assertEquals(99, DeviceCatalog.fitManufacturerId("Power2Max"))
        assertEquals(100, DeviceCatalog.fitManufacturerId("Campagnolo"))
        assertEquals(101, DeviceCatalog.fitManufacturerId("NPE"))
        assertEquals(263, DeviceCatalog.fitManufacturerId("Favero"))
        assertEquals(123, DeviceCatalog.fitManufacturerId("Polar"))
    }

    @Test
    fun garminTacxNeo2tFirstClassSupport() {
        val neo2t = DeviceCatalog.profile("tacx_neo_2t")!!
        assertEquals("Garmin Tacx", neo2t.brand)
        assertEquals("NEO 2T Smart (T2875)", neo2t.modelName)
        assertEquals(89, neo2t.fitManufacturerID)
        assertEquals(2875, neo2t.fitProductID)

        assertTrue(neo2t.supportedProtocols.contains(DeviceProtocolKind.ftms))
        assertTrue(neo2t.supportedProtocols.contains(DeviceProtocolKind.antFEC))
        assertTrue(neo2t.supportedProtocols.contains(DeviceProtocolKind.cps))
        assertTrue(neo2t.supportedProtocols.contains(DeviceProtocolKind.csc))

        assertTrue(neo2t.capabilities.supportsRoadFeel)
        assertTrue(neo2t.capabilities.supportsDownhillDrive)
        assertTrue(neo2t.capabilities.supportsLeftRightBalance)
        assertTrue(neo2t.capabilities.supportsVirtualShifting)
        assertFalse(neo2t.capabilities.supportsCalibration)
        assertEquals(-5.0, neo2t.capabilities.minGradePercent, 0.001)
        assertEquals(25.0, neo2t.capabilities.maxGradePercent, 0.001)
        assertEquals(2200, neo2t.capabilities.maxPowerWatts)

        assertEquals("tacx_neo_2t", DeviceCatalog.match(name = "Tacx Neo 2T 41289")?.id)
        assertEquals("tacx_neo_2t", DeviceCatalog.match(name = "Garmin Tacx NEO 2T")?.id)
        assertEquals("tacx_neo_2t", DeviceCatalog.match(name = "NEO 2T")?.id)
        assertEquals("tacx_neo_2t", DeviceCatalog.match(name = "T2875")?.id)
        assertEquals(
            "tacx_neo_2t",
            DeviceCatalog.match(name = "Unknown", disManufacturer = "Garmin", disModel = "T2875")?.id
        )

        assertTrue(DeviceCatalog.search("Garmin").any { it.id == "tacx_neo_2t" })
        assertTrue(DeviceCatalog.search("Tacx").any { it.id == "tacx_neo_2t" })

        val neoSeries = listOf(
            "tacx_neo_2t",
            "tacx_neo_3m",
            "tacx_neo_2",
            "tacx_neo_smart",
            "tacx_neo_bike_plus",
            "tacx_neo_bike_smart"
        )
        for (id in neoSeries) {
            val p = DeviceCatalog.profile(id)!!
            assertEquals("Garmin Tacx", p.brand)
            assertTrue(p.capabilities.supportsRoadFeel)
            assertTrue(p.capabilities.supportsDownhillDrive)
            assertTrue(p.capabilities.supportsLeftRightBalance)
        }
    }

    @Test
    fun tacxRoadSurfacePatternMapping() {
        assertEquals(TacxRoadSurfacePattern.off, TacxRoadSurfacePattern.from(SurfaceType.pavedSmooth))
        assertEquals(TacxRoadSurfacePattern.concretePlates, TacxRoadSurfacePattern.from(SurfaceType.pavedRough))
        assertEquals(TacxRoadSurfacePattern.gravel, TacxRoadSurfacePattern.from(SurfaceType.gravel))
        assertEquals(TacxRoadSurfacePattern.offRoad, TacxRoadSurfacePattern.from(SurfaceType.dirt))
        assertEquals(10, TacxRoadSurfacePattern.entries.size)
    }

    @Test
    fun matchIdentifiesKeyDevices() {
        assertEquals("wahoo_kickr_bike_pro", DeviceCatalog.match(name = "KICKR BIKE PRO 1A2B")?.id)
        assertEquals("tacx_neo_2t", DeviceCatalog.match(name = "Tacx NEO 2T 4567")?.id)
        assertEquals("favero_assioma_duo", DeviceCatalog.match(name = "ASSIOMA DUO 12345")?.id)
        assertEquals("polar_h10", DeviceCatalog.match(name = "Polar H10 9A8B7C6D")?.id)
        assertEquals("garmin_edge_1050", DeviceCatalog.match(name = "Garmin Edge 1050")?.id)
        assertEquals("keiser_m3i", DeviceCatalog.match(name = "M3", manufacturerCompanyId = 0x0102)?.id)
        assertEquals("concept2_bikeerg", DeviceCatalog.match(name = "PM5 432109876 BikeErg")?.id)
        assertEquals("elite_sterzo_smart", DeviceCatalog.match(name = "STERZO SMART")?.id)
        assertEquals("zwift_click", DeviceCatalog.match(name = "Zwift Click")?.id)
        assertEquals("core_body_temp", DeviceCatalog.match(name = "CORE 12345")?.id)
    }

    @Test
    fun matchIdentifiesExpandedCatalogDevicesAndUuidFallbacks() {
        assertEquals("van_rysel_d500", DeviceCatalog.match(name = "Van Rysel D500")?.id)
        assertEquals("peloton_bike_plus", DeviceCatalog.match(name = "Peloton Bike+")?.id)
        assertEquals("echelon_connect_ex5", DeviceCatalog.match(name = "Echelon EX-5")?.id)
        assertEquals("shimano_di2_dfly", DeviceCatalog.match(name = "Shimano Di2")?.id)
        assertEquals("garmin_varia_radar", DeviceCatalog.match(name = "Garmin Varia")?.id)
        assertEquals("moxy_smo2", DeviceCatalog.match(name = "Moxy SmO2")?.id)
        assertEquals("quarq_tyrewiz", DeviceCatalog.match(name = "Quarq TyreWiz")?.id)
        assertEquals("npe_cable", DeviceCatalog.match(name = "NPE CABLE")?.id)

        val echelonUuid = UUID.fromString("0BF669F0-45F2-11E7-9598-0800200C9A66")
        val di2Uuid = UUID.fromString("000018EF-5348-494D-414E-4F5F424C4500")
        val radarUuid = UUID.fromString("6A4E3200-667B-11E3-949A-0800200C9A66")
        val moxyUuid = UUID.fromString("6404D801-4CB9-11E8-9C2D-FA7AE01BBEBC")
        val antFecUuid = UUID.fromString("6E40FEC1-B5A3-F393-E0A9-E50E24DCCA9E")

        assertNotNull(DeviceCatalog.match(name = null, advertisedServiceUuids = listOf(echelonUuid)))
        assertEquals("shimano_di2_dfly", DeviceCatalog.match(name = null, advertisedServiceUuids = listOf(di2Uuid))?.id)
        assertEquals("garmin_varia_radar", DeviceCatalog.match(name = null, advertisedServiceUuids = listOf(radarUuid))?.id)
        assertEquals("moxy_smo2", DeviceCatalog.match(name = null, advertisedServiceUuids = listOf(moxyUuid))?.id)
        assertEquals(
            DeviceCategory.smartTrainer,
            DeviceCatalog.inferCategory(name = "Unknown FE-C Trainer", advertisedServiceUuids = listOf(antFecUuid))
        )
    }

    @Test
    fun matchDistinguishesSpecificWahooModels() {
        assertEquals("wahoo_kickr_bike_shift", DeviceCatalog.match(name = "KICKR BIKE SHIFT 1234")?.id)
        assertEquals("wahoo_kickr_headwind", DeviceCatalog.match(name = "KICKR HEADWIND 9999")?.id)
        assertEquals("wahoo_kickr_climb", DeviceCatalog.match(name = "KICKR CLIMB 8888")?.id)
        assertEquals("wahoo_kickr_core", DeviceCatalog.match(name = "KICKR CORE 7777")?.id)
        assertEquals("wahoo_kickr_move", DeviceCatalog.match(name = "KICKR MOVE 6666")?.id)
    }

    @Test
    fun inferCategoryForStandardServicesAndKeiser() {
        val ftms = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
        val cps = UUID.fromString("00001818-0000-1000-8000-00805f9b34fb")
        val csc = UUID.fromString("00001816-0000-1000-8000-00805f9b34fb")
        val hrm = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")

        assertEquals(DeviceCategory.smartTrainer, DeviceCatalog.inferCategory("Unknown Trainer", listOf(ftms)))
        assertEquals(DeviceCategory.smartBike, DeviceCatalog.inferCategory("Smart Bike XYZ", listOf(ftms)))
        assertEquals(DeviceCategory.powerMeter, DeviceCatalog.inferCategory("Power Pod", listOf(cps)))
        assertEquals(DeviceCategory.speedCadence, DeviceCatalog.inferCategory("Wheel Sensor", listOf(csc)))
        assertEquals(DeviceCategory.heartRateMonitor, DeviceCatalog.inferCategory("Chest Strap", listOf(hrm)))
        assertEquals(DeviceCategory.smartBike, DeviceCatalog.inferCategory(null, emptyList(), manufacturerCompanyId = 0x0102))
    }

    @Test
    fun searchFiltersByQueryAndCategory() {
        val wahooAll = DeviceCatalog.search("Wahoo")
        assertTrue(wahooAll.isNotEmpty())
        assertTrue(wahooAll.all { it.brand == "Wahoo" || it.displayName.contains("Wahoo", ignoreCase = true) })

        val wahooHrms = DeviceCatalog.search("Wahoo", category = DeviceCategory.heartRateMonitor)
        assertTrue(wahooHrms.size >= 3)
        assertTrue(wahooHrms.all { it.category == DeviceCategory.heartRateMonitor })

        val allTrainers = DeviceCatalog.search("", category = DeviceCategory.smartTrainer)
        assertEquals(DeviceCatalog.profiles(DeviceCategory.smartTrainer).size, allTrainers.size)
    }

    @Test
    fun simulatorHasAll7PresetsIncludingTacxNeo2t() {
        assertEquals(7, BikeSimulator.presets.size)
        val sim = BikeSimulator()
        sim.setActivePresetId("garmin_tacx_neo_2t")
        assertEquals("garmin_tacx_neo_2t", sim.activePreset.id)
        assertTrue(sim.activePreset.supportsRoadFeel)
        assertTrue(sim.activePreset.supportsDownhillDrive)
        assertTrue(sim.activePreset.supportsLeftRightBalance)

        sim.resetForRide()
        sim.applyRoadSurface(TacxRoadSurfacePattern.cobblestonesHard, 80)
        assertEquals(TacxRoadSurfacePattern.cobblestonesHard, sim.activeRoadSurfacePattern.value)

        sim.step(dt = 1.0, ftp = 250)
        assertNotNull(sim.leftRightBalancePercent.value)
        assertNotNull(sim.virtualGear.value)
        assertNotNull(sim.hrvRmssdMs.value)
        assertNotNull(sim.coreTempCelsius.value)
    }
}
