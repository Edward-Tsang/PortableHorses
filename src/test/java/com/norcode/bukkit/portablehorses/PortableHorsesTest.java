package com.norcode.bukkit.portablehorses;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class PortableHorsesTest {

	@Test
	public void parsesTimeDeltas() {
		assertEquals(TimeUnit.DAYS.toMillis(30), PortableHorses.timeDeltaToMillis("30d"));
		assertEquals(TimeUnit.MINUTES.toMillis(90), PortableHorses.timeDeltaToMillis("1h 30m"));
		assertEquals(TimeUnit.SECONDS.toMillis(5), PortableHorses.timeDeltaToMillis("5s"));
		assertEquals(250, PortableHorses.timeDeltaToMillis("250ms"));
		assertEquals(0, PortableHorses.timeDeltaToMillis("nonsense"));
	}

	@Test
	public void formatsConstantNames() {
		assertEquals("Skeleton horse", Saddles.friendlyName("SKELETON_HORSE"));
		assertEquals("Horse", Saddles.friendlyName("HORSE"));
	}
}
