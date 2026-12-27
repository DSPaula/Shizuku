package dev.dspaula.ext.features.updater;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UpdateVersionComparatorTest {

    @Test
    public void comparesShizukuRevisionTagsAccurately() {
        assertTrue(UpdateVersionComparator.isNewer("v13.6.0.r1105.abc1234", "13.6.0.r1100.d950de53"));
        assertFalse(UpdateVersionComparator.isNewer("v13.6.0.r1100.d950de53", "13.6.0.r1100.d950de53"));
        assertFalse(UpdateVersionComparator.isNewer("13.6.0.r1096.8c183702", "13.6.0.r1100.d950de53"));
    }

    @Test
    public void comparesStandardSemverVersions() {
        assertTrue(UpdateVersionComparator.isNewer("v14.0.0", "13.6.0.r1100.d950de53"));
        assertTrue(UpdateVersionComparator.isNewer("13.7.0", "13.6.0.r1100.d950de53"));
        assertFalse(UpdateVersionComparator.isNewer("13.5.9", "13.6.0"));
        assertFalse(UpdateVersionComparator.isNewer("", "13.6.0"));
    }
}
