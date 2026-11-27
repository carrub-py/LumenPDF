import React from 'react';
import {
  BookOpen,
  Crop,
  GraduationCap,
  Moon,
  Play,
  ScrollText,
  Square,
  Sun,
  Sunset,
  X,
} from 'lucide-react';
import type { ComfortProfile, ReaderPreferences, ReadingMode, ReadingTheme } from '../types/lumen';

interface ComfortPopoverProps {
  preferences: ReaderPreferences;
  isAutoScrolling: boolean;
  onUpdate: (patch: Partial<ReaderPreferences>) => void;
  onApplyProfile: (profile: ComfortProfile) => void;
  onToggleAutoScroll: () => void;
  onClose: () => void;
}

export const ComfortPopover: React.FC<ComfortPopoverProps> = ({
  preferences,
  isAutoScrolling,
  onUpdate,
  onApplyProfile,
  onToggleAutoScroll,
  onClose,
}) => {
  const themes: Array<{ id: ReadingTheme; label: string; bg: string; fg: string }> = [
    { id: 'NORMAL', label: 'Día', bg: '#FFFFFF', fg: '#191D26' },
    { id: 'SEPIA', label: 'Sepia', bg: '#F4EBD6', fg: '#3E2E18' },
    { id: 'NIGHT', label: 'Noche', bg: '#1A1E26', fg: '#E6EAF3' },
    { id: 'LOW_CONTRAST', label: 'Suave', bg: '#E1E3E8', fg: '#262A33' },
  ];

  const modes: Array<{ id: ReadingMode; label: string }> = [
    { id: 'VERTICAL_SCROLL', label: 'Continuo' },
    { id: 'SINGLE_PAGE', label: 'Página' },
    { id: 'DOUBLE_PAGE', label: 'Doble libro' },
  ];

  return (
    <div className="popover-card" onClick={(e) => e.stopPropagation()}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 12 }}>
        <strong style={{ fontSize: 15, display: 'flex', alignItems: 'center', gap: 8 }}>
          <Sun size={17} color="var(--primary)" /> Brillo y Comodidad Visual
        </strong>
        <button type="button" className="icon-btn" style={{ width: 28, height: 28 }} onClick={onClose}>
          <X size={16} />
        </button>
      </div>

      {/* 1-Click Profiles */}
      <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>Perfiles rápidos (1 clic)</div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 6, marginBottom: 14 }}>
        <button type="button" className="btn" style={{ flexDirection: 'column', gap: 4, padding: '8px 4px', fontSize: 12 }} onClick={() => onApplyProfile('DAY')}>
          <Sun size={15} /> Día
        </button>
        <button type="button" className="btn" style={{ flexDirection: 'column', gap: 4, padding: '8px 4px', fontSize: 12 }} onClick={() => onApplyProfile('WARM')}>
          <Sunset size={15} /> Cálida
        </button>
        <button type="button" className="btn" style={{ flexDirection: 'column', gap: 4, padding: '8px 4px', fontSize: 12 }} onClick={() => onApplyProfile('NIGHT')}>
          <Moon size={15} /> Noche
        </button>
        <button type="button" className="btn" style={{ flexDirection: 'column', gap: 4, padding: '8px 4px', fontSize: 12 }} onClick={() => onApplyProfile('STUDY')}>
          <GraduationCap size={15} /> Estudio
        </button>
      </div>

      {/* Brightness / Warm / Extra Dim */}
      <div
        style={{
          padding: 12,
          borderRadius: 12,
          background: 'var(--surface-2)',
          display: 'flex',
          flexDirection: 'column',
          gap: 11,
          marginBottom: 14,
        }}
      >
        <div>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12.5, marginBottom: 4 }}>
            <span>Brillo de lectura</span>
            <strong style={{ color: 'var(--primary)' }}>{Math.round(preferences.brightness * 100)}%</strong>
          </div>
          <input
            type="range"
            className="range-slider"
            style={{ width: '100%' }}
            min={0.18}
            max={1}
            step={0.02}
            value={preferences.brightness}
            onChange={(e) => {
              const val = Number(e.target.value);
              onUpdate({ brightness: val });
              if (preferences.syncHardwareBrightness) {
                window.lumenApi.setHardwareBrightness(val * 100);
              }
            }}
          />
          <label style={{ display: 'flex', alignItems: 'center', gap: 7, fontSize: 11.5, color: 'var(--text-muted)', marginTop: 4, cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={preferences.syncHardwareBrightness}
              onChange={(e) => {
                onUpdate({ syncHardwareBrightness: e.target.checked });
                if (e.target.checked) {
                  window.lumenApi.setHardwareBrightness(preferences.brightness * 100);
                }
              }}
            />
            Controlar también el brillo físico (en notebooks compatibles)
          </label>
        </div>

        <div>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12.5, marginBottom: 4 }}>
            <span>Filtro cálido (anti luz azul)</span>
            <strong style={{ color: '#FF9800' }}>{Math.round((preferences.warmFilterAlpha / 0.42) * 100)}%</strong>
          </div>
          <input
            type="range"
            className="range-slider"
            style={{ width: '100%' }}
            min={0}
            max={0.42}
            step={0.02}
            value={preferences.warmFilterAlpha}
            onChange={(e) => onUpdate({ warmFilterAlpha: Number(e.target.value) })}
          />
        </div>

        <div>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12.5, marginBottom: 4 }}>
            <span>Filtro Ultra Tenue (a oscuras)</span>
            <strong style={{ color: 'var(--secondary)' }}>{Math.round((preferences.extraDimAlpha / 0.72) * 100)}%</strong>
          </div>
          <input
            type="range"
            className="range-slider"
            style={{ width: '100%' }}
            min={0}
            max={0.72}
            step={0.02}
            value={preferences.extraDimAlpha}
            onChange={(e) => onUpdate({ extraDimAlpha: Number(e.target.value) })}
          />
        </div>
      </div>

      {/* Page Theme */}
      <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>Tono de página</div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 8, marginBottom: 14 }}>
        {themes.map((t) => {
          const active = preferences.readingTheme === t.id;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => onUpdate({ readingTheme: t.id })}
              style={{
                background: t.bg,
                color: t.fg,
                border: active ? '2.5px solid var(--primary)' : '1px solid var(--border)',
                borderRadius: 12,
                padding: '9px 4px',
                cursor: 'pointer',
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                gap: 2,
              }}
            >
              <strong style={{ fontSize: 14 }}>Aa</strong>
              <span style={{ fontSize: 11 }}>{t.label}</span>
            </button>
          );
        })}
      </div>

      {/* Reading Mode */}
      <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 6 }}>Modo de vista</div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 6, marginBottom: 14 }}>
        {modes.map((m) => (
          <button
            key={m.id}
            type="button"
            className={`chip ${preferences.readingMode === m.id ? 'active' : ''}`}
            style={{ justifyContent: 'center', padding: '7px 6px' }}
            onClick={() => onUpdate({ readingMode: m.id })}
          >
            <BookOpen size={13} /> {m.label}
          </button>
        ))}
      </div>

      {/* Margin Crop */}
      <label
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          padding: '10px 12px',
          borderRadius: 12,
          background: 'var(--surface-2)',
          marginBottom: 12,
          cursor: 'pointer',
        }}
      >
        <span style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13 }}>
          <Crop size={16} color="var(--primary)" /> Recorte automático de márgenes
        </span>
        <input
          type="checkbox"
          checked={preferences.cropMarginsEnabled}
          onChange={(e) => onUpdate({ cropMarginsEnabled: e.target.checked })}
        />
      </label>

      {/* Auto-scroll */}
      <div
        style={{
          padding: '10px 12px',
          borderRadius: 12,
          background: 'var(--surface-2)',
          display: 'flex',
          flexDirection: 'column',
          gap: 8,
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <span style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13 }}>
            <ScrollText size={16} color="var(--primary)" /> Auto-scroll manos libres
          </span>
          <button
            type="button"
            className={`btn ${isAutoScrolling ? 'btn-danger' : 'btn-primary'}`}
            style={{ padding: '4px 10px', fontSize: 12 }}
            onClick={() => {
              onToggleAutoScroll();
              onClose();
            }}
          >
            {isAutoScrolling ? (
              <>
                <Square size={12} /> Detener
              </>
            ) : (
              <>
                <Play size={12} /> Iniciar
              </>
            )}
          </button>
        </div>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 11.5, color: 'var(--text-muted)' }}>
          <span>Lento</span>
          <input
            type="range"
            className="range-slider"
            style={{ flex: 1 }}
            min={25}
            max={260}
            step={5}
            value={preferences.autoScrollSpeedPxPerSec}
            onChange={(e) => onUpdate({ autoScrollSpeedPxPerSec: Number(e.target.value) })}
          />
          <span>Rápido</span>
        </div>
      </div>
    </div>
  );
};
