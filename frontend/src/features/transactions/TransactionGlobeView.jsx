import { useCallback, useEffect, useRef, useState } from 'react';
import Button from '../../components/common/Button';
import Spinner from '../../components/feedback/Spinner';
import 'cesium/Build/Cesium/Widgets/widgets.css';

const FALLBACK_BANK = {
  name: 'Scrooge Global Bank, Singapore',
  countryCode: 'SG',
  latitude: 1.3521,
  longitude: 103.8198,
};

const toFiniteNumber = (value, fallback = 0) => {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
};

const differsFrom = (latitude, longitude, otherLatitude, otherLongitude, epsilon = 0.0001) =>
  Math.abs(latitude - otherLatitude) > epsilon || Math.abs(longitude - otherLongitude) > epsilon;

const hashToUnit = (value) => {
  const text = String(value ?? '');
  let hash = 0;
  for (let i = 0; i < text.length; i += 1) {
    hash = (hash * 31 + text.charCodeAt(i)) >>> 0;
  }
  return hash / 0xffffffff;
};

const jitterCoordinate = (latitude, longitude, clientId) => {
  const unit = hashToUnit(clientId);
  const angle = unit * Math.PI * 2;
  const radius = 0.12; // degrees; small but separates overlapping pins
  return {
    latitude: latitude + Math.sin(angle) * radius,
    longitude: longitude + Math.cos(angle) * radius,
  };
};

const resolveFlowCoordinates = (flow, bankLatitude, bankLongitude) => {
  const fromLatitude = toFiniteNumber(flow?.fromLatitude, bankLatitude);
  const fromLongitude = toFiniteNumber(flow?.fromLongitude, bankLongitude);
  const toLatitude = toFiniteNumber(flow?.toLatitude, bankLatitude);
  const toLongitude = toFiniteNumber(flow?.toLongitude, bankLongitude);
  const direction = String(flow?.direction || '').toUpperCase();

  if (direction === 'INBOUND') {
    return differsFrom(fromLatitude, fromLongitude, bankLatitude, bankLongitude)
      ? { latitude: fromLatitude, longitude: fromLongitude }
      : { latitude: toLatitude, longitude: toLongitude };
  }

  if (direction === 'OUTBOUND') {
    return differsFrom(toLatitude, toLongitude, bankLatitude, bankLongitude)
      ? { latitude: toLatitude, longitude: toLongitude }
      : { latitude: fromLatitude, longitude: fromLongitude };
  }

  return differsFrom(toLatitude, toLongitude, bankLatitude, bankLongitude)
    ? { latitude: toLatitude, longitude: toLongitude }
    : { latitude: fromLatitude, longitude: fromLongitude };
};

const CLIENT_PIN_DATA_URL = `data:image/svg+xml;utf8,${encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 44 56">' +
    '<path d="M22 1C11.5 1 3 9.5 3 20c0 14.5 17.1 31.8 18.1 32.8.5.5 1.3.5 1.8 0C23.9 51.8 41 34.5 41 20 41 9.5 32.5 1 22 1z" fill="#38bdf8" stroke="#e2e8f0" stroke-width="2"/>' +
    '<circle cx="22" cy="20" r="7" fill="#0f172a"/>' +
  '</svg>'
)}`;
const DEFAULT_GLOBE_ALTITUDE = 22000000.0;
const FOCUS_GLOBE_ALTITUDE = 3200000.0;
const FOCUS_CAMERA_PITCH = -86;
const FOCUS_CAMERA_HEADING = 0;
const loadCesiumModule = () => import('cesium');

function TransactionGlobeView({
  flows = [],
  bank = FALLBACK_BANK,
  terrain = null,
  loading = false,
  fraudAreas = [],
  focusArea = null,
  hasActiveFilters = false,
  onClearFilters = null,
}) {
  const containerRef = useRef(null);
  const viewerRef = useRef(null);
  const cesiumRef = useRef(null);
  const [initError, setInitError] = useState('');
  const [viewerReadyVersion, setViewerReadyVersion] = useState(0);

  const bankLatitude = toFiniteNumber(bank?.latitude, FALLBACK_BANK.latitude);
  const bankLongitude = toFiniteNumber(bank?.longitude, FALLBACK_BANK.longitude);
  const showRecenterButton = !loading && !initError && flows.length > 0;

  const flyToDefaultView = useCallback((durationSeconds = 1.6) => {
    const viewer = viewerRef.current;
    const Cesium = cesiumRef.current;
    if (!viewer || !Cesium) {
      return;
    }

    viewer.camera.cancelFlight();
    viewer.camera.flyTo({
      destination: Cesium.Cartesian3.fromDegrees(bankLongitude, bankLatitude, DEFAULT_GLOBE_ALTITUDE),
      duration: durationSeconds,
      orientation: {
        heading: 0,
        pitch: Cesium.Math.toRadians(-89),
        roll: 0,
      },
      easingFunction: Cesium.EasingFunction.QUADRATIC_IN_OUT,
      complete: () => {
        viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY);
      },
    });
  }, [bankLatitude, bankLongitude]);

  const handleRecenter = useCallback(() => {
    flyToDefaultView();
  }, [flyToDefaultView]);

  useEffect(() => {
    let cancelled = false;

    const initViewer = async () => {
      if (loading || !containerRef.current || viewerRef.current) {
        return;
      }

      try {
        const Cesium = await loadCesiumModule();
        if (cancelled || !containerRef.current || viewerRef.current) {
          return;
        }

        cesiumRef.current = Cesium;

        let terrainProvider;
        if (terrain?.url) {
          const headers = terrain?.accessToken ? { Authorization: `Bearer ${terrain.accessToken}` } : undefined;
          const terrainResource = new Cesium.Resource({
            url: terrain.url,
            headers,
          });
          terrainProvider = await Cesium.CesiumTerrainProvider.fromUrl(terrainResource);
        }

        const baseLayer = new Cesium.ImageryLayer(
          new Cesium.OpenStreetMapImageryProvider({
            url: 'https://tile.openstreetmap.org/',
          })
        );

        if (cancelled || !containerRef.current || viewerRef.current) {
          return;
        }

        const viewer = new Cesium.Viewer(containerRef.current, {
          animation: false,
          timeline: false,
          geocoder: false,
          sceneModePicker: false,
          baseLayerPicker: false,
          baseLayer,
          navigationHelpButton: false,
          homeButton: false,
          fullscreenButton: false,
          infoBox: false,
          selectionIndicator: false,
          shouldAnimate: false,
          terrainProvider,
        });

        viewer.scene.globe.enableLighting = true;
        viewer.scene.screenSpaceCameraController.enableCollisionDetection = false;
        viewer.scene.screenSpaceCameraController.minimumZoomDistance = 550000.0;
        viewer.scene.screenSpaceCameraController.maximumZoomDistance = 52000000.0;
        viewer.camera.constrainedAxis = Cesium.Cartesian3.UNIT_Z;
        viewer.camera.setView({
          destination: Cesium.Cartesian3.fromDegrees(bankLongitude, bankLatitude, DEFAULT_GLOBE_ALTITUDE),
          orientation: {
            heading: 0,
            pitch: Cesium.Math.toRadians(-89),
            roll: 0,
          },
        });

        viewerRef.current = viewer;
        setViewerReadyVersion((previous) => previous + 1);
        setInitError('');
      } catch (error) {
        setInitError(error?.message || 'Unable to initialize Cesium global view.');
      }
    };

    initViewer();

    return () => {
      cancelled = true;
    };
  }, [bankLatitude, bankLongitude, loading, terrain?.accessToken, terrain?.url]);

  useEffect(() => () => {
    if (viewerRef.current) {
      viewerRef.current.destroy();
      viewerRef.current = null;
    }
    cesiumRef.current = null;
  }, []);

  useEffect(() => {
    const viewer = viewerRef.current;
    const Cesium = cesiumRef.current;
    if (!viewer || !Cesium || !focusArea || loading || initError) {
      return;
    }

    const latitude = Number(focusArea?.latitude);
    const longitude = Number(focusArea?.longitude);
    if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
      return;
    }

    viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY);
    viewer.camera.cancelFlight();
    viewer.camera.flyTo({
      destination: Cesium.Cartesian3.fromDegrees(longitude, latitude, FOCUS_GLOBE_ALTITUDE),
      duration: 1.7,
      orientation: {
        heading: Cesium.Math.toRadians(FOCUS_CAMERA_HEADING),
        pitch: Cesium.Math.toRadians(FOCUS_CAMERA_PITCH),
        roll: 0,
      },
      easingFunction: Cesium.EasingFunction.QUADRATIC_IN_OUT,
      complete: () => {
        viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY);
      },
    });
  }, [focusArea, initError, loading, viewerReadyVersion]);

  useEffect(() => {
    const viewer = viewerRef.current;
    const Cesium = cesiumRef.current;
    if (!viewer || !Cesium) {
      return;
    }

    viewer.entities.removeAll();
    const markerScaleByDistance = new Cesium.NearFarScalar(700000.0, 0.38, 32000000.0, 0.06);
    const labelScaleByDistance = new Cesium.NearFarScalar(700000.0, 1.18, 32000000.0, 0.88);
    const labelOffsetScaleByDistance = new Cesium.NearFarScalar(700000.0, 1.35, 32000000.0, 0.75);

    const riskFillByLevel = {
      low: Cesium.Color.fromCssColorString('rgba(34,197,94,0.22)'),
      medium: Cesium.Color.fromCssColorString('rgba(245,158,11,0.24)'),
      high: Cesium.Color.fromCssColorString('rgba(239,68,68,0.24)'),
    };
    const riskOutlineByLevel = {
      low: Cesium.Color.fromCssColorString('rgba(34,197,94,0.70)'),
      medium: Cesium.Color.fromCssColorString('rgba(245,158,11,0.75)'),
      high: Cesium.Color.fromCssColorString('rgba(239,68,68,0.78)'),
    };
    const focusedCountryCode = String(focusArea?.countryCode || '').trim().toUpperCase();

    (fraudAreas || []).forEach((area) => {
      const latitude = toFiniteNumber(area?.latitude, 0);
      const longitude = toFiniteNumber(area?.longitude, 0);
      if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
        return;
      }

      const level = String(area?.riskLevel || '').trim().toLowerCase();
      const fill = riskFillByLevel[level] || riskFillByLevel.low;
      const outline = riskOutlineByLevel[level] || riskOutlineByLevel.low;
      const isFocused = focusedCountryCode && String(area?.countryCode || '').trim().toUpperCase() === focusedCountryCode;

      viewer.entities.add({
        id: `fraud-area-${String(area?.countryCode || '').trim().toUpperCase()}`,
        position: Cesium.Cartesian3.fromDegrees(longitude, latitude),
        ellipse: {
          semiMinorAxis: isFocused ? 260000.0 : 220000.0,
          semiMajorAxis: isFocused ? 380000.0 : 320000.0,
          height: 0,
          material: fill,
          outline: true,
          outlineColor: outline,
          outlineWidth: isFocused ? 3 : 2,
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
      });

      if (isFocused) {
        viewer.entities.add({
          id: `fraud-focus-${String(area?.countryCode || '').trim().toUpperCase()}`,
          position: Cesium.Cartesian3.fromDegrees(longitude, latitude),
          point: {
            pixelSize: 14,
            color: Cesium.Color.fromCssColorString('#f8fafc'),
            outlineColor: Cesium.Color.fromCssColorString('#22d3ee'),
            outlineWidth: 3,
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
          },
          label: {
            text: String(area?.countryCode || '').trim().toUpperCase(),
            font: '700 14px "Segoe UI", sans-serif',
            fillColor: Cesium.Color.fromCssColorString('#e2e8f0'),
            style: Cesium.LabelStyle.FILL_AND_OUTLINE,
            outlineColor: Cesium.Color.fromCssColorString('rgba(2,6,23,0.95)'),
            outlineWidth: 4,
            showBackground: false,
            horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
            verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
            pixelOffset: new Cesium.Cartesian2(0, -18),
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
          },
        });
      }
    });

    const renderedKeys = new Set();

    flows.forEach((flow) => {
      const clientId = String(flow?.clientId || '').trim();
      const { latitude, longitude } = resolveFlowCoordinates(flow, bankLatitude, bankLongitude);
      const key = `${clientId}|${latitude.toFixed(4)}|${longitude.toFixed(4)}`;
      if (renderedKeys.has(key)) {
        return;
      }
      renderedKeys.add(key);

      const adjusted = clientId ? jitterCoordinate(latitude, longitude, clientId) : { latitude, longitude };
      const clientLabel = `Client ${clientId || '-'}`;

      viewer.entities.add({
        position: Cesium.Cartesian3.fromDegrees(adjusted.longitude, adjusted.latitude),
        billboard: {
          image: CLIENT_PIN_DATA_URL,
          verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
          scale: 1.0,
          scaleByDistance: markerScaleByDistance,
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
        label: {
          text: clientLabel,
          font: '600 16px "Segoe UI", sans-serif',
          fillColor: Cesium.Color.fromCssColorString('#f8fafc'),
          style: Cesium.LabelStyle.FILL_AND_OUTLINE,
          outlineColor: Cesium.Color.fromCssColorString('rgba(2,6,23,0.98)'),
          outlineWidth: 4,
          showBackground: false,
          horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
          verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
          pixelOffset: new Cesium.Cartesian2(0, -56),
          pixelOffsetScaleByDistance: labelOffsetScaleByDistance,
          eyeOffset: new Cesium.Cartesian3(0, 0, -20),
          scaleByDistance: labelScaleByDistance,
          translucencyByDistance: new Cesium.NearFarScalar(700000.0, 1.0, 32000000.0, 0.9),
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
      });
    });
  }, [bankLatitude, bankLongitude, flows, focusArea, fraudAreas, viewerReadyVersion]);

  const emptyStateTitle = hasActiveFilters
    ? 'No mapped flows for current filters'
    : 'No mapped international flows yet';
  const emptyStateMessage = hasActiveFilters
    ? 'No international transaction flow matches your current filters. Adjust or clear them to see activity.'
    : 'International transfer activity will appear here once qualifying transactions are available.';

  return (
    <div>
      <div className="relative overflow-hidden rounded-panel border border-crm-border bg-crm-surfaceAlt/60">
        <div ref={containerRef} className="h-[520px] min-h-[420px] w-full" />

        {showRecenterButton ? (
          <button
            type="button"
            onClick={handleRecenter}
            aria-label="Re-center globe"
            className="absolute bottom-4 right-4 z-20 inline-flex h-12 w-12 items-center justify-center rounded-full border border-slate-300/90 bg-white/95 text-slate-700 shadow-[0_6px_14px_rgba(15,23,42,0.32)] transition-colors hover:bg-white"
          >
            <svg viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
              <circle cx="12" cy="12" r="4" />
              <path d="M12 2v3M12 19v3M2 12h3M19 12h3" />
            </svg>
          </button>
        ) : null}

        {loading ? (
          <div className="absolute inset-0 z-10 flex items-center justify-center bg-crm-bg/70 backdrop-blur-sm">
            <div className="flex items-center gap-2 text-sm text-crm-textMuted">
              <Spinner />
              <span>Loading global transaction flow...</span>
            </div>
          </div>
        ) : null}

        {!loading && initError ? (
          <div className="absolute inset-0 z-10 flex items-center justify-center bg-crm-bg/80 px-6 text-center">
            <p className="max-w-md text-sm text-crm-danger">{initError}</p>
          </div>
        ) : null}

        {!loading && !initError && flows.length === 0 ? (
          <div className="absolute inset-0 z-10 flex items-center justify-center bg-gradient-to-b from-slate-900/30 via-slate-900/50 to-slate-950/70 px-4">
            <div className="w-full max-w-lg rounded-2xl border border-crm-border/80 bg-crm-bg/85 p-6 text-center shadow-[0_20px_40px_rgba(2,8,23,0.45)] backdrop-blur-sm sm:p-7">
              <div className="mx-auto inline-flex h-12 w-12 items-center justify-center rounded-full border border-cyan-200/40 bg-cyan-300/15 text-cyan-100">
                <svg viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
                  <circle cx="12" cy="12" r="9" />
                  <path d="M12 7v6" />
                  <circle cx="12" cy="16.8" r="0.8" fill="currentColor" stroke="none" />
                </svg>
              </div>

              <h3 className="mt-4 text-lg font-semibold text-crm-text">{emptyStateTitle}</h3>
              <p className="mt-2 text-sm leading-relaxed text-crm-textMuted">{emptyStateMessage}</p>

              {hasActiveFilters && onClearFilters ? (
                <div className="mt-5">
                  <Button variant="secondary" size="sm" onClick={onClearFilters}>
                    Clear filters
                  </Button>
                </div>
              ) : null}
            </div>
          </div>
        ) : null}
      </div>
    </div>
  );
}

export default TransactionGlobeView;
