package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Piecewise-linear function mapping block Y height to a spawn probability in [0, 1].
 */
public final class ProbabilityCurve {
	public record Point(double y, double value) {
		public Point {
			if (!Double.isFinite(y)) {
				throw new IllegalArgumentException("Non-finite curve y: " + y);
			}
			if (!Double.isFinite(value)) {
				throw new IllegalArgumentException("Non-finite curve value: " + value);
			}
		}
	}

	private final List<Point> points;

	public ProbabilityCurve(List<Point> points) {
		Objects.requireNonNull(points, "points");
		List<Point> sorted = new ArrayList<>(points);
		sorted.sort(Comparator.comparingDouble(Point::y));
		if (sorted.isEmpty()) {
			sorted.add(new Point(0.0, 0.0));
		}
		this.points = Collections.unmodifiableList(sorted);
	}

	public static ProbabilityCurve constant(double value) {
		return new ProbabilityCurve(List.of(new Point(0.0, value)));
	}

	public static ProbabilityCurve of(Point... points) {
		return new ProbabilityCurve(List.of(points));
	}

	public static ProbabilityCurve defaultLavaSurface() {
		return new ProbabilityCurve(List.of(
			new Point(-64.0, 0.004),
			new Point(0.0, 0.004),
			new Point(32.0, 0.003),
			new Point(64.0, 0.0025),
			new Point(128.0, 0.001),
			new Point(256.0, 0.0005)
		));
	}

	public static ProbabilityCurve defaultLavaUnderground() {
		return new ProbabilityCurve(List.of(
			new Point(-64.0, 0.012),
			new Point(-16.0, 0.010),
			new Point(10.0, 0.008),
			new Point(32.0, 0.002),
			new Point(64.0, 0.0)
		));
	}

	public static ProbabilityCurve defaultWaterSurface() {
		return new ProbabilityCurve(List.of(
			new Point(0.0, 0.008),
			new Point(64.0, 0.010),
			new Point(128.0, 0.006),
			new Point(256.0, 0.002)
		));
	}

	public static ProbabilityCurve defaultWaterUnderground() {
		return new ProbabilityCurve(List.of(
			new Point(-64.0, 0.006),
			new Point(0.0, 0.008),
			new Point(48.0, 0.004),
			new Point(96.0, 0.0)
		));
	}

	public List<Point> points() {
		return this.points;
	}

	/**
	 * Evaluates the curve at block height y, clamping outside the first/last control point.
	 */
	public double evaluate(double y) {
		int size = this.points.size();
		if (size == 0) {
			return 0.0;
		}
		Point first = this.points.get(0);
		if (y <= first.y()) {
			return clampProbability(first.value());
		}
		Point last = this.points.get(size - 1);
		if (y >= last.y()) {
			return clampProbability(last.value());
		}
		for (int i = 0; i < size - 1; i++) {
			Point a = this.points.get(i);
			Point b = this.points.get(i + 1);
			if (y >= a.y() && y <= b.y()) {
				double span = b.y() - a.y();
				if (span <= 1.0e-12) {
					return clampProbability(b.value());
				}
				double t = (y - a.y()) / span;
				return clampProbability(a.value() + (b.value() - a.value()) * t);
			}
		}
		return clampProbability(last.value());
	}

	/**
	 * Duplicates outer endpoint values at +-1 step so edges stay flat when editing.
	 */
	public ProbabilityCurve makeFlatEdges() {
		if (this.points.size() == 1) {
			Point p = this.points.get(0);
			return new ProbabilityCurve(List.of(
				new Point(p.y() - 64.0, p.value()),
				p,
				new Point(p.y() + 64.0, p.value())
			));
		}
		List<Point> copy = new ArrayList<>(this.points);
		Point first = copy.get(0);
		Point second = copy.get(1);
		if (Math.abs(first.value() - second.value()) > 1.0e-9) {
			copy.add(0, new Point(first.y() - 16.0, first.value()));
		}
		Point last = copy.get(copy.size() - 1);
		Point prev = copy.get(copy.size() - 2);
		if (Math.abs(last.value() - prev.value()) > 1.0e-9) {
			copy.add(new Point(last.y() + 16.0, last.value()));
		}
		return new ProbabilityCurve(copy);
	}

	public JsonArray toJson() {
		JsonArray array = new JsonArray();
		for (Point point : this.points) {
			JsonObject obj = new JsonObject();
			obj.addProperty("y", point.y());
			obj.addProperty("v", point.value());
			array.add(obj);
		}
		return array;
	}

	public static ProbabilityCurve fromJson(JsonElement element, ProbabilityCurve fallback) {
		if (element == null || !element.isJsonArray()) {
			return fallback;
		}
		List<Point> parsed = new ArrayList<>();
		for (JsonElement item : element.getAsJsonArray()) {
			if (!item.isJsonObject()) {
				continue;
			}
			JsonObject obj = item.getAsJsonObject();
			if (obj.has("y") && obj.has("v")) {
				double y = obj.get("y").getAsDouble();
				double v = obj.get("v").getAsDouble();
				if (Double.isFinite(y) && Double.isFinite(v)) {
					parsed.add(new Point(y, v));
				}
			}
		}
		return parsed.isEmpty() ? fallback : new ProbabilityCurve(parsed);
	}

	private static double clampProbability(double value) {
		return Math.max(0.0, Math.min(1.0, value));
	}

	@Override
	public boolean equals(Object obj) {
		return this == obj || (obj instanceof ProbabilityCurve other && this.points.equals(other.points));
	}

	@Override
	public int hashCode() {
		return this.points.hashCode();
	}
}
