import React, { useEffect, useRef, useState } from 'react';
import { Eraser, PenTool, Trash2, Undo2 } from 'lucide-react';

interface Stroke {
  color: string;
  width: number;
  points: Array<{ x: number; y: number }>;
}

interface AnkiScratchpadProps {
  cardId: string;
  lightSurface?: boolean;
}

const COLORS_DARK = ['#f5ba4b', '#7da6ff', '#4cd98c', '#ff6b6b', '#eef1f8'];
const COLORS_LIGHT = ['#1d2638', '#2b4c8c', '#1b8c52', '#d9383a', '#b56e00'];

export const AnkiScratchpad: React.FC<AnkiScratchpadProps> = ({ cardId, lightSurface = false }) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const strokesRef = useRef<Stroke[]>([]);
  const activeStrokeRef = useRef<Stroke | null>(null);
  const palette = lightSurface ? COLORS_LIGHT : COLORS_DARK;

  const [color, setColor] = useState(palette[0]);
  const [width, setWidth] = useState(3);
  const [strokeCount, setStrokeCount] = useState(0);

  // Clear scratchpad when moving to a new card
  useEffect(() => {
    strokesRef.current = [];
    activeStrokeRef.current = null;
    setStrokeCount(0);
    redraw();
  }, [cardId]);

  useEffect(() => {
    setColor(palette[0]);
  }, [lightSurface]);

  const redraw = () => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;

    const targetW = Math.round(rect.width * dpr);
    const targetH = Math.round(rect.height * dpr);
    if (canvas.width !== targetW || canvas.height !== targetH) {
      canvas.width = targetW;
      canvas.height = targetH;
    }

    ctx.save();
    ctx.scale(dpr, dpr);
    ctx.clearRect(0, 0, rect.width, rect.height);

    // Subtle dot grid background for writing formulas / kanjis
    ctx.fillStyle = lightSurface ? 'rgba(28, 36, 54, 0.12)' : 'rgba(148, 168, 209, 0.14)';
    const step = 20;
    for (let x = step; x < rect.width; x += step) {
      for (let y = step; y < rect.height; y += step) {
        ctx.fillRect(x, y, 1.4, 1.4);
      }
    }

    const drawStroke = (s: Stroke) => {
      if (s.points.length === 0) return;
      ctx.beginPath();
      ctx.strokeStyle = s.color;
      ctx.lineWidth = s.width;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.moveTo(s.points[0].x, s.points[0].y);
      for (let i = 1; i < s.points.length; i++) {
        ctx.lineTo(s.points[i].x, s.points[i].y);
      }
      if (s.points.length === 1) {
        ctx.lineTo(s.points[0].x + 0.5, s.points[0].y + 0.5);
      }
      ctx.stroke();
    };

    for (const s of strokesRef.current) drawStroke(s);
    if (activeStrokeRef.current) drawStroke(activeStrokeRef.current);
    ctx.restore();
  };

  useEffect(() => {
    const onResize = () => redraw();
    window.addEventListener('resize', onResize);
    const timer = window.setTimeout(redraw, 30);
    return () => {
      window.removeEventListener('resize', onResize);
      window.clearTimeout(timer);
    };
  }, [lightSurface]);

  const getPoint = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  };

  const handlePointerDown = (e: React.PointerEvent<HTMLCanvasElement>) => {
    e.currentTarget.setPointerCapture(e.pointerId);
    const pt = getPoint(e);
    activeStrokeRef.current = { color, width, points: [pt] };
    redraw();
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!activeStrokeRef.current) return;
    activeStrokeRef.current.points.push(getPoint(e));
    redraw();
  };

  const handlePointerUp = () => {
    if (!activeStrokeRef.current) return;
    strokesRef.current = [...strokesRef.current, activeStrokeRef.current];
    activeStrokeRef.current = null;
    setStrokeCount(strokesRef.current.length);
    redraw();
  };

  const handleUndo = () => {
    if (strokesRef.current.length === 0) return;
    strokesRef.current = strokesRef.current.slice(0, -1);
    setStrokeCount(strokesRef.current.length);
    redraw();
  };

  const handleClear = () => {
    strokesRef.current = [];
    activeStrokeRef.current = null;
    setStrokeCount(0);
    redraw();
  };

  return (
    <div className="anki-scratchpad">
      <div className="anki-scratchpad-bar">
        <span className="anki-scratchpad-title">
          <PenTool size={13} /> Pizarra de práctica
        </span>
        <div className="anki-scratchpad-colors">
          {palette.map((c) => (
            <button
              key={c}
              type="button"
              className={`anki-swatch ${color === c ? 'active' : ''}`}
              style={{ background: c }}
              onClick={() => setColor(c)}
              title="Color de trazo"
            />
          ))}
        </div>
        <div className="anki-scratchpad-tools">
          <button
            type="button"
            className={`btn btn-icon ${width === 2 ? 'btn-primary' : ''}`}
            onClick={() => setWidth(2)}
            title="Trazo fino"
            style={{ fontSize: 11, padding: '2px 7px' }}
          >
            Fino
          </button>
          <button
            type="button"
            className={`btn btn-icon ${width === 4 ? 'btn-primary' : ''}`}
            onClick={() => setWidth(4)}
            title="Trazo grueso"
            style={{ fontSize: 11, padding: '2px 7px' }}
          >
            Medio
          </button>
          <button
            type="button"
            className="btn btn-icon"
            onClick={handleUndo}
            disabled={strokeCount === 0}
            title="Deshacer último trazo"
          >
            <Undo2 size={14} />
          </button>
          <button
            type="button"
            className="btn btn-icon"
            onClick={handleClear}
            disabled={strokeCount === 0}
            title="Limpiar pizarra"
          >
            {strokeCount > 0 ? <Trash2 size={14} /> : <Eraser size={14} />}
          </button>
        </div>
      </div>
      <canvas
        ref={canvasRef}
        className="anki-scratchpad-canvas"
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        onPointerCancel={handlePointerUp}
      />
    </div>
  );
};
