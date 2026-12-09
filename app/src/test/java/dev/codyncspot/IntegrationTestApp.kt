package dev.codyncspot

import dev.codyncspot.data.Clock
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.fake.FakeSpotRepository
import dev.codyncspot.fake.SpotFixtures

/** The production presentation with a replaceable data boundary; used only by JVM tests. */
class IntegrationTestApp : SpotApp() {
    var providedRepository: SpotRepository = FakeSpotRepository()
    override val repository: SpotRepository get() = providedRepository
    override val clock = Clock { SpotFixtures.NOW }
}
