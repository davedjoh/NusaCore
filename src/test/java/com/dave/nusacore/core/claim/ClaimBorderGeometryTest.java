package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.claim.ClaimBorderGeometry.Point;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClaimBorderGeometryTest {
    @Test
    void perimeterHasSixtyFourOverStepDistinctPoints() {
        for (int step : new int[] {1, 2, 4, 8, 16}) {
            List<Point> points = ClaimBorderGeometry.perimeter(3, -2, 70.0, step);
            assertEquals(64 / step, points.size(), "point count for step " + step);
            assertEquals(points.size(), new HashSet<>(points).size(), "no repeated point for step " + step);
        }
    }

    @Test
    void everyPointSitsOnTheChunkEdgeAtTheRequestedHeight() {
        double minX = 3 * 16;
        double minZ = -2 * 16;
        for (Point p : ClaimBorderGeometry.perimeter(3, -2, 70.0, 2)) {
            assertEquals(70.0, p.y());
            assertTrue(p.x() >= minX && p.x() <= minX + 16, "x inside the chunk span: " + p);
            assertTrue(p.z() >= minZ && p.z() <= minZ + 16, "z inside the chunk span: " + p);
            boolean onXEdge = p.x() == minX || p.x() == minX + 16;
            boolean onZEdge = p.z() == minZ || p.z() == minZ + 16;
            assertTrue(onXEdge || onZEdge, "on the outline, not inside it: " + p);
        }
    }

    @Test
    void allFourCornersAreIncludedForNegativeChunks() {
        List<Point> points = ClaimBorderGeometry.perimeter(-1, -1, 10.0, 4);
        assertTrue(points.contains(new Point(-16, 10.0, -16)));
        assertTrue(points.contains(new Point(0, 10.0, -16)));
        assertTrue(points.contains(new Point(-16, 10.0, 0)));
        assertTrue(points.contains(new Point(0, 10.0, 0)));
    }

    @Test
    void aStepThatDoesNotDivideTheChunkIsRejected() {
        for (int step : new int[] {0, -2, 3, 5, 17, 32}) {
            assertThrows(IllegalArgumentException.class,
                    () -> ClaimBorderGeometry.perimeter(0, 0, 0.0, step), "step " + step);
        }
    }
}
