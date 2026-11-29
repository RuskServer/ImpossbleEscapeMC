package com.lunar_prototype.impossbleEscapeMC.ai;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScavDoorPassageTest {
    @ParameterizedTest
    @ValueSource(ints = {-1, 1})
    void passageCentersBodyBetweenOpenLeafAndOppositeFrame(int side) {
        double center = -32.5;
        double thickness = 3.0 / 16;
        double nearEdge = center + side * .5;
        double farEdge = center - side * .5;
        double leafEnd = nearEdge - side * thickness;
        double passage = center + ScavDoorPassage.freeCenterOffset(center, nearEdge - side * thickness / 2, thickness);
        assertEquals(Math.abs(passage - farEdge), Math.abs(passage - leafEnd), 1e-9);
        assertTrue(Math.abs(passage - leafEnd) > .30 + .10);
    }
}
