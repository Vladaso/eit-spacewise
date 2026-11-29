import math
import unittest

import numpy as np

from eitscan.fit import Floor, fit_box


def box_points(w, d, h, yaw_deg, n=20000, seed=0):
    rng = np.random.default_rng(seed)
    p = rng.uniform([-w / 2, -d / 2, 0.0], [w / 2, d / 2, h], size=(n, 3))
    a = math.radians(yaw_deg)
    R = np.array([[math.cos(a), -math.sin(a), 0], [math.sin(a), math.cos(a), 0], [0, 0, 1]])
    return p @ R.T + np.array([1.0, -2.0, 0.0])


class FitBoxTest(unittest.TestCase):
    floor = Floor(normal=np.array([0.0, 0.0, 1.0]), offset=0.0)

    def test_rotated_box_on_the_floor(self):
        box = fit_box(box_points(0.8, 0.5, 0.9, 30), self.floor)
        w, d, h = box.size
        self.assertAlmostEqual(w, 0.8, delta=0.03)
        self.assertAlmostEqual(d, 0.5, delta=0.03)
        self.assertAlmostEqual(h, 0.9, delta=0.03)
        self.assertGreaterEqual(w, d)
        self.assertTrue(np.all(np.isfinite(box.corners)))

    def test_raised_floor_offset(self):
        floor = Floor(normal=np.array([0.0, 0.0, 1.0]), offset=-0.2)   # floor plane at z = 0.2
        pts = box_points(0.6, 0.6, 0.5, 0) + np.array([0, 0, 0.2])
        self.assertAlmostEqual(fit_box(pts, floor).size[2], 0.5, delta=0.03)

    def test_empty_object_raises(self):
        with self.assertRaises(ValueError):
            fit_box(np.zeros((0, 3)), self.floor)


if __name__ == "__main__":
    unittest.main()
