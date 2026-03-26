import { useEffect, useMemo, useRef, useState } from 'react';
import Spinner from '../../components/feedback/Spinner';
import { formatCurrency } from '../../utils/formatters';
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

function TransactionGlobeView({
  flows = [],
  summary = null,
  bank = FALLBACK_BANK,
  terrain = null,
  loading = false,
}) {
  const containerRef = useRef(null);
  const viewerRef = useRef(null);
  const cesiumRef = useRef(null);
  const [initError, setInitError] = useState('');

  const bankLatitude = toFiniteNumber(bank?.latitude, FALLBACK_BANK.latitude);
  const bankLongitude = toFiniteNumber(bank?.longitude, FALLBACK_BANK.longitude);
  const bankName = String(bank?.name || FALLBACK_BANK.name);

  const resolvedSummary = useMemo(() => {
    if (summary) {
      return summary;
    }

    return flows.reduce(
      (accumulator, flow) => {
        const isInbound = String(flow?.direction || '').toUpperCase() === 'INBOUND';
        if (isInbound) {
          accumulator.inboundCount += 1;
          accumulator.inboundAmount += toFiniteNumber(flow?.amount);
        } else {
          accumulator.outboundCount += 1;
          accumulator.outboundAmount += toFiniteNumber(flow?.amount);
        }
        return accumulator;
      },
      { inboundCount: 0, outboundCount: 0, inboundAmount: 0, outboundAmount: 0 }
    );
  }, [flows, summary]);

  useEffect(() => {
    let cancelled = false;

    const initViewer = async () => {
      if (loading || !containerRef.current || viewerRef.current) {
        return;
      }

      try {
        const Cesium = await import('cesium');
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
          homeButton: true,
          fullscreenButton: false,
          infoBox: false,
          selectionIndicator: false,
          shouldAnimate: false,
          terrainProvider,
        });

        viewer.scene.globe.enableLighting = true;
        viewer.scene.screenSpaceCameraController.enableCollisionDetection = false;
        viewer.camera.setView({
          destination: Cesium.Cartesian3.fromDegrees(bankLongitude, bankLatitude, 22000000),
          orientation: {
            heading: 0,
            pitch: Cesium.Math.toRadians(-89),
            roll: 0,
          },
        });

        viewerRef.current = viewer;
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
    if (!viewer || !Cesium) {
      return;
    }

    viewer.entities.removeAll();

    viewer.entities.add({
      position: Cesium.Cartesian3.fromDegrees(bankLongitude, bankLatitude),
      point: {
        pixelSize: 11,
        color: Cesium.Color.fromCssColorString('#38bdf8'),
        outlineColor: Cesium.Color.fromCssColorString('#0f172a'),
        outlineWidth: 2,
      },
      label: {
        text: bankName,
        font: '13px Segoe UI',
        fillColor: Cesium.Color.WHITE,
        pixelOffset: new Cesium.Cartesian2(0, -24),
      },
    });

    flows.forEach((flow) => {
      const fromLatitude = toFiniteNumber(flow?.fromLatitude, bankLatitude);
      const fromLongitude = toFiniteNumber(flow?.fromLongitude, bankLongitude);
      const toLatitude = toFiniteNumber(flow?.toLatitude, bankLatitude);
      const toLongitude = toFiniteNumber(flow?.toLongitude, bankLongitude);
      const direction = String(flow?.direction || '').toUpperCase() === 'INBOUND' ? 'INBOUND' : 'OUTBOUND';
      const amount = toFiniteNumber(flow?.amount);

      const lineColor = direction === 'INBOUND'
        ? Cesium.Color.fromCssColorString('#22c55e')
        : Cesium.Color.fromCssColorString('#f97316');

      const midpointHeight = Math.max(220000, Math.min(2000000, amount * 900));
      const midpointLongitude = (fromLongitude + toLongitude) / 2;
      const midpointLatitude = (fromLatitude + toLatitude) / 2;

      viewer.entities.add({
        polyline: {
          positions: Cesium.Cartesian3.fromDegreesArrayHeights([
            fromLongitude,
            fromLatitude,
            0,
            midpointLongitude,
            midpointLatitude,
            midpointHeight,
            toLongitude,
            toLatitude,
            0,
          ]),
          width: 2.2,
          material: lineColor.withAlpha(0.9),
          clampToGround: false,
          arcType: Cesium.ArcType.GEODESIC,
        },
      });
    });
  }, [bankLatitude, bankLongitude, bankName, flows]);

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2 text-xs">
        <span className="rounded-full border border-emerald-500/40 bg-emerald-500/10 px-2.5 py-1 text-emerald-200">
          Inbound: {resolvedSummary.inboundCount} ({formatCurrency(resolvedSummary.inboundAmount, 'SGD')})
        </span>
        <span className="rounded-full border border-orange-500/45 bg-orange-500/10 px-2.5 py-1 text-orange-200">
          Outbound: {resolvedSummary.outboundCount} ({formatCurrency(resolvedSummary.outboundAmount, 'SGD')})
        </span>
        {terrain?.type ? (
          <span className="rounded-full border border-crm-border bg-crm-surfaceAlt/70 px-2.5 py-1 text-crm-textMuted">
            Cesium source: {terrain.type}
          </span>
        ) : null}
      </div>

      <div className="relative overflow-hidden rounded-panel border border-crm-border bg-crm-surfaceAlt/60">
        <div ref={containerRef} className="h-[520px] min-h-[420px] w-full" />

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
          <div className="absolute inset-0 z-10 flex items-center justify-center bg-crm-bg/70 px-6 text-center">
            <p className="max-w-md text-sm text-crm-textMuted">
              No international transaction flow matches the current filters.
            </p>
          </div>
        ) : null}
      </div>
    </div>
  );
}

export default TransactionGlobeView;
