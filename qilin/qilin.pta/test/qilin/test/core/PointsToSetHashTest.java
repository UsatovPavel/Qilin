/* Qilin - a Java Pointer Analysis Framework
 * Copyright (C) 2021-2030 Qilin developers
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation, either version 3.0 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Lesser Public License for more details.
 *
 * You should have received a copy of the GNU General Lesser Public
 * License along with this program.  If not, see
 * <https://www.gnu.org/licenses/lgpl-3.0.en.html>.
 */

package qilin.test.core;

import org.junit.Test;
import qilin.core.sets.DoublePointsToSet;
import qilin.core.sets.HybridPointsToSet;
import qilin.core.sets.PointsToSetInternal;
import qilin.core.sets.UnmodifiablePointsToSet;

import java.util.HashMap;
import java.util.HashSet;

import static org.junit.Assert.*;

public class PointsToSetHashTest {
    private static HybridPointsToSet ids(int... numbers) {
        HybridPointsToSet result = new HybridPointsToSet();
        for (int id : numbers) result.add(id);
        return result;
    }

    private static UnmodifiablePointsToSet wrap(PointsToSetInternal set) {
        return new UnmodifiablePointsToSet(null, set);
    }

    private static void checkLookup(PointsToSetInternal a, PointsToSetInternal b) {
        var left = wrap(a);
        var right = wrap(b);
        assertEquals(left, right);
        var keys = new HashSet<UnmodifiablePointsToSet>();
        keys.add(left);
        var map = new HashMap<UnmodifiablePointsToSet, String>();
        map.put(left, "answer");
        assertTrue(keys.contains(right));
        assertEquals("answer", map.get(right));
        assertEquals(left.pointsToSetHashCode(), right.pointsToSetHashCode());
        assertEquals(left.hashCode(), right.hashCode());
    }

    @Test
    public void equalAgapiRowsInReverseOrder() {
        checkLookup(ids(17686, 17690), ids(17690, 17686));
    }

    @Test
    public void oldAndNewPartitionsDoNotAffectLookup() {
        var split = new DoublePointsToSet();
        split.add(4);
        split.flushNew();
        assertFalse(split.add(4));
        split.addAll(ids(4, 2), null);
        assertEquals(2, split.size());
        checkLookup(split, ids(2, 4));
        split.flushNew();
        checkLookup(split, ids(2, 4));
    }

    @Test
    public void exposedPartitionsCanOverlap() {
        var split = new DoublePointsToSet();
        split.add(1);
        split.flushNew();
        split.getNewSet().add(1);
        checkLookup(split, ids(1));
    }

    @Test
    public void crossingTheArrayLimitDoesNotChangeTheContract() {
        for (int size : new int[]{0, 1, 16, 17, 33}) {
            var forwards = ids();
            var split = new DoublePointsToSet();
            for (int i = 1; i <= size; i++) {
                forwards.add(i);
                split.add(size + 1 - i);
                if (i == 9) split.flushNew();
            }
            checkLookup(forwards, split);
        }
    }

    @Test
    public void equalSumsDoNotImplyEquality() {
        var left = wrap(ids(1, 4));
        var right = wrap(ids(2, 3));
        assertEquals(left.hashCode(), right.hashCode());
        assertNotEquals(left, right);
    }

    @Test
    public void laterQueriesSeeMutations() {
        var underlying = ids(2);
        var view = wrap(underlying);
        int initial = view.hashCode();
        underlying.add(1);
        assertNotEquals(initial, view.hashCode());
        assertEquals(wrap(ids(1, 2)).hashCode(), view.hashCode());
        underlying.clear();
        assertEquals(wrap(ids()).hashCode(), view.hashCode());
    }
}
