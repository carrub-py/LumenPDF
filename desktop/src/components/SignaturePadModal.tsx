import React, { useEffect, useRef, useState } from 'react';
import { Check, Eraser, PenTool, X } from 'lucide-react';
import type { NormalizedPoint, SavedSignature } from '../types/lumen';
import { simplifyPoints } from '../utils/geometry';

interface SignaturePadModalProps {
  existingSignature: SavedSignature | null;
  onSave: (signature: SavedSignature) => void;
  onDelete?: () => void;
  onClose: () => void;
}

export const SignaturePadModal: React.FC<SignaturePadModalProps> = ({
  existingSignature,
  onSave,
  onDelete,
  onClose,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [strokes, setStrokes] = useState<NormalizedPoint[][]>(existingSignature?.strokes || []);
  const [liveStroke, setLiveStroke] = useState<NormalizedPoint[]>([]);
  const drawingRef = useRef(false);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    const w = canvas.width;
    const h = canvas.height;
    ctx.clearRect(0, 0, w, h);

    // Subtle baseline guide
    ctx.save();
    ctx.strokeStyle = 'rgba(148, 168, 209, 0.28)';
    ctx.lineWidth = 1.5;
    ctx.setLineDash([6, 6]);
    ctx.beginPath();
    ctx.moveTo(28, h * 0.78);
    ctx.lineTo(w - 28, h * 0.78);
    ctx.stroke();
    ctx.restore();

    const drawCurve = (pts: NormalizedPoint[]) => {
      if (!pts.length) return;
      ctx.save();
      ctx.strokeStyle = '#111827';
      ctx.fillStyle = '#111827';
      ctx.lineWidth = 3.2;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      if (pts.length === 1) {
        ctx.beginPath();
        ctx.arc(pts[0].x * w, pts[0].y * h, 1.8, 0, Math.PI * 2);
        ctx.fill();
      } else {
        ctx.beginPath();
        ctx.moveTo(pts[0].x * w, pts[0].y * h);
        for (let i = 1; i < pts.length; i++) {
          const prev = pts[i - 1];
          const curr = pts[i];
          ctx.quadraticCurveTo(prev.x * w, prev.y * h, ((prev.x + curr.x) * 0.5) * w, ((prev.y + curr.y) * 0.5) * h);
        }
        const last = pts[pts.length - 1];
        ctx.lineTo(last.x * w, last.y * h);
        ctx.stroke();
      }
      ctx.restore();
    };

    for (const s of strokes) drawCurve(s);
    if (liveStroke.length > 0) drawCurve(liveStroke);
  }, [strokes, liveStroke]);

  const toNorm = (e: React.PointerEvent<HTMLCanvasElement>): NormalizedPoint | null => {
    const el = canvasRef.current;
    if (!el) return null;
    const r = el.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return null;
    return {
      x: Math.max(0.01, Math.min(0.99, (e.clientX - r.left) / r.width)),
      y: Math.max(0.01, Math.min(0.99, (e.clientY - r.top) / r.height)),
    };
  };

  const handleSave = () => {
    if (strokes.length === 0) return;
    // Normalize bounding box cleanly into [0.05..0.95] so signature always stamps crisp & centered
    let minX = 1;
    let maxX = 0;
    let minY = 1;
    let maxY = 0;
    for (const s of strokes) {
      for (const p of s) {
        if (p.x < minX) minX = p.x;
        if (p.x > maxX) maxX = p.x;
        if (p.y < minY) minY = p.y;
        if (p.y > maxY) maxY = p.y;
      }
    }
    const spanX = Math.max(0.08, maxX - minX);
    const spanY = Math.max(0.08, maxY - minY);
    const normalized = strokes.map((s) =>
      simplifyPoints(
        s.map((p) => ({
          x: 0.04 + ((p.x - minX) / spanX) * 0.92,
          y: 0.08 + ((p.y - minY) / spanY) * 0.84,
        })),
        0.004,
      ),
    );
    onSave({ strokes: normalized, updatedAt: Date.now() });
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" style={{ maxWidth: 520 }} onClick={(e) => e.stopPropagation()}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 10 }}>
          <h3 style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 8 }}>
            <PenTool size={18} color="var(--primary)" /> Firma manuscrita guardada
          </h3>
          <button type="button" className="icon-btn" onClick={onClose}>
            <X size={17} />
          </button>
        </div>
        <p style={{ margin: '0 0 12px', fontSize: 12.8, color: 'var(--text-muted)' }}>
          Dibujá tu firma una sola vez con el mouse o touchpad. Después tocá cualquier lugar del PDF en modo{' '}
          <strong>Firma (G)</strong> para estamparla al instante.
        </p>

        <div
          style={{
            borderRadius: 14,
            overflow: 'hidden',
            border: '2px solid var(--border)',
            background: '#FFFFFF',
            touchAction: 'none',
          }}
        >
          <canvas
            ref={canvasRef}
            width={920}
            height={300}
            style={{ width: '100%', height: 170, display: 'block', cursor: 'crosshair' }}
            onPointerDown={(e) => {
              if (e.button !== 0) return;
              const pt = toNorm(e);
              if (!pt) return;
              e.currentTarget.setPointerCapture(e.pointerId);
              drawingRef.current = true;
              setLiveStroke([pt]);
            }}
            onPointerMove={(e) => {
              if (!drawingRef.current) return;
              const pt = toNorm(e);
              if (pt) setLiveStroke((prev) => [...prev, pt]);
            }}
            onPointerUp={(e) => {
              if (!drawingRef.current) return;
              drawingRef.current = false;
              try {
                e.currentTarget.releasePointerCapture(e.pointerId);
              } catch {
                // ignore
              }
              if (liveStroke.length > 0) {
                setStrokes((prev) => [...prev, liveStroke]);
              }
              setLiveStroke([]);
            }}
          />
        </div>

        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: 14, gap: 8 }}>
          <div style={{ display: 'flex', gap: 8 }}>
            <button type="button" className="btn" onClick={() => setStrokes([])}>
              <Eraser size={15} /> Limpiar
            </button>
            {existingSignature && onDelete && (
              <button
                type="button"
                className="btn btn-danger"
                onClick={() => {
                  onDelete();
                  onClose();
                }}
              >
                Eliminar firma
              </button>
            )}
          </div>
          <div style={{ display: 'flex', gap: 8 }}>
            <button type="button" className="btn" onClick={onClose}>
              Cancelar
            </button>
            <button
              type="button"
              className="btn btn-primary"
              disabled={strokes.length === 0}
              onClick={handleSave}
            >
              <Check size={15} /> Guardar y usar
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
