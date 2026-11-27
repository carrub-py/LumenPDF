import React, { useEffect, useState } from 'react';
import { Coffee, Pause, Play, RotateCcw, Timer, Volume2, VolumeX } from 'lucide-react';
import { playGentleChime } from '../pdf/ttsEngine';

interface PomodoroControlProps {
  onNotify: (msg: string) => void;
}

export const PomodoroControl: React.FC<PomodoroControlProps> = ({ onNotify }) => {
  const [open, setOpen] = useState(false);
  const [remainingSec, setRemainingSec] = useState(0);
  const [isPaused, setIsPaused] = useState(false);
  const [modeLabel, setModeLabel] = useState<'Estudio' | 'Descanso'>('Estudio');
  const [soundEnabled, setSoundEnabled] = useState(true);
  const [customMinutes, setCustomMinutes] = useState('30');

  useEffect(() => {
    if (remainingSec <= 0 || isPaused) return;
    const id = window.setInterval(() => {
      setRemainingSec((prev) => {
        if (prev <= 1) {
          if (soundEnabled) playGentleChime();
          onNotify(
            modeLabel === 'Estudio'
              ? '¡Sesión Pomodoro terminada! Tomate unos minutos para descansar la vista.'
              : '¡Fin del descanso! Listo para retomar la lectura.',
          );
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [remainingSec > 0, isPaused, soundEnabled, modeLabel, onNotify]);

  const startTimer = (minutes: number, mode: 'Estudio' | 'Descanso' = 'Estudio') => {
    if (minutes <= 0) {
      setRemainingSec(0);
      setIsPaused(false);
      return;
    }
    setModeLabel(mode);
    setRemainingSec(Math.round(minutes * 60));
    setIsPaused(false);
    setOpen(false);
    onNotify(`${mode === 'Estudio' ? 'Pomodoro' : 'Descanso'} iniciado: ${minutes} min`);
  };

  const mins = Math.floor(remainingSec / 60);
  const secs = remainingSec % 60;
  const formatted = `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  const isRunning = remainingSec > 0;

  return (
    <div style={{ position: 'relative' }}>
      <button
        type="button"
        className={`btn ${isRunning ? 'btn-primary' : ''}`}
        style={{ height: 32, padding: '0 11px', fontSize: 12.5 }}
        title="Temporizador Pomodoro (clic para configurar)"
        onClick={() => setOpen((v) => !v)}
      >
        <Timer size={15} />
        <span>{isRunning ? `${formatted}${isPaused ? ' ⏸' : ''}` : 'Pomodoro'}</span>
      </button>

      {open && (
        <div
          className="popover-card"
          style={{ width: 310, top: 38, right: 0 }}
          onClick={(e) => e.stopPropagation()}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 12 }}>
            <strong style={{ fontSize: 14.5, display: 'flex', alignItems: 'center', gap: 7 }}>
              <Timer size={16} color="var(--primary)" /> Temporizador Pomodoro
            </strong>
            <button
              type="button"
              className="icon-btn"
              style={{ width: 28, height: 28 }}
              title={soundEnabled ? 'Silenciar aviso sonoro' : 'Activar aviso sonoro'}
              onClick={() => setSoundEnabled((v) => !v)}
            >
              {soundEnabled ? <Volume2 size={15} /> : <VolumeX size={15} />}
            </button>
          </div>

          {isRunning && (
            <div
              style={{
                padding: 12,
                borderRadius: 12,
                background: 'var(--surface-2)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                marginBottom: 12,
              }}
            >
              <div>
                <div style={{ fontSize: 11, color: 'var(--primary)', fontWeight: 700, textTransform: 'uppercase' }}>
                  {modeLabel}
                </div>
                <div style={{ fontSize: 24, fontWeight: 700, fontVariantNumeric: 'tabular-nums' }}>{formatted}</div>
              </div>
              <div style={{ display: 'flex', gap: 6 }}>
                <button type="button" className="icon-btn active" onClick={() => setIsPaused((p) => !p)}>
                  {isPaused ? <Play size={16} /> : <Pause size={16} />}
                </button>
                <button
                  type="button"
                  className="icon-btn"
                  title="Detener"
                  onClick={() => {
                    setRemainingSec(0);
                    setIsPaused(false);
                  }}
                >
                  <RotateCcw size={16} />
                </button>
              </div>
            </div>
          )}

          <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>Sesión de lectura</div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 6, marginBottom: 12 }}>
            {[15, 25, 45, 60].map((m) => (
              <button key={m} type="button" className="btn" style={{ padding: '6px 0' }} onClick={() => startTimer(m, 'Estudio')}>
                {m} m
              </button>
            ))}
          </div>

          <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>Descanso rápido</div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: 6, marginBottom: 12 }}>
            <button type="button" className="btn" onClick={() => startTimer(5, 'Descanso')}>
              <Coffee size={14} /> 5 min
            </button>
            <button type="button" className="btn" onClick={() => startTimer(10, 'Descanso')}>
              <Coffee size={14} /> 10 min
            </button>
          </div>

          <div style={{ display: 'flex', gap: 6 }}>
            <input
              type="number"
              min={1}
              max={180}
              className="input"
              style={{ padding: '6px 10px' }}
              value={customMinutes}
              onChange={(e) => setCustomMinutes(e.target.value)}
              placeholder="Minutos"
            />
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => {
                const parsed = Number.parseInt(customMinutes, 10);
                if (parsed >= 1 && parsed <= 180) startTimer(parsed, 'Estudio');
              }}
            >
              Iniciar
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
