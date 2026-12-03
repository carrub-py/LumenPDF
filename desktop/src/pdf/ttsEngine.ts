export interface TtsSnapshot {
  isSpeaking: boolean;
  isPaused: boolean;
  pageIndex: number;
}

export function splitIntoSpeechChunks(rawText: string, maxChars = 320): string[] {
  const cleaned = rawText.replace(/\s+/g, ' ').trim();
  if (!cleaned) return [];
  const sentences = cleaned.split(/(?<=[.!?;:])\s+/);
  const chunks: string[] = [];
  let buf = '';
  for (const s of sentences) {
    if (!s.trim()) continue;
    if (buf.length + s.length + 1 <= maxChars) {
      buf = buf ? `${buf} ${s}` : s;
    } else {
      if (buf) chunks.push(buf);
      if (s.length <= maxChars) {
        buf = s;
      } else {
        for (let i = 0; i < s.length; i += maxChars) {
          chunks.push(s.slice(i, i + maxChars).trim());
        }
        buf = '';
      }
    }
  }
  if (buf) chunks.push(buf);
  return chunks;
}

export class DesktopTtsController {
  private chunks: string[] = [];
  private idx = 0;
  private pageIndex = -1;
  private rate = 1.0;
  private speaking = false;
  private paused = false;
  private onChange: (snap: TtsSnapshot) => void;
  private onPageDone: (pageIndex: number) => void;

  constructor(onChange: (snap: TtsSnapshot) => void, onPageDone: (pageIndex: number) => void) {
    this.onChange = onChange;
    this.onPageDone = onPageDone;
  }

  private emit() {
    this.onChange({
      isSpeaking: this.speaking,
      isPaused: this.paused,
      pageIndex: this.pageIndex,
    });
  }

  setRate(rate: number) {
    this.rate = Math.max(0.75, Math.min(2.0, rate));
    if (this.speaking && !this.paused) {
      window.speechSynthesis.cancel();
      this.speakCurrent();
    }
  }

  speakPage(pageIndex: number, text: string): boolean {
    if (typeof window === 'undefined' || !('speechSynthesis' in window)) return false;
    const chunks = splitIntoSpeechChunks(text);
    if (chunks.length === 0) return false;
    window.speechSynthesis.cancel();
    this.chunks = chunks;
    this.idx = 0;
    this.pageIndex = pageIndex;
    this.speaking = true;
    this.paused = false;
    this.emit();
    this.speakCurrent();
    return true;
  }

  pause() {
    if (!this.speaking) return;
    window.speechSynthesis.cancel();
    this.paused = true;
    this.emit();
  }

  resume() {
    if (!this.speaking || !this.paused) return;
    this.paused = false;
    this.emit();
    this.speakCurrent();
  }

  stop() {
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
    this.chunks = [];
    this.idx = 0;
    this.pageIndex = -1;
    this.speaking = false;
    this.paused = false;
    this.emit();
  }

  private pickVoice(): SpeechSynthesisVoice | null {
    const voices = window.speechSynthesis.getVoices();
    return (
      voices.find((v) => v.lang.toLowerCase() === 'es-ar') ||
      voices.find((v) => v.lang.toLowerCase().startsWith('es')) ||
      voices[0] ||
      null
    );
  }

  private speakCurrent() {
    const chunk = this.chunks[this.idx];
    if (!chunk) return;
    const utter = new SpeechSynthesisUtterance(chunk);
    const voice = this.pickVoice();
    if (voice) utter.voice = voice;
    utter.lang = voice?.lang || 'es-AR';
    utter.rate = this.rate;
    utter.onend = () => {
      if (!this.speaking || this.paused) return;
      if (this.idx + 1 < this.chunks.length) {
        this.idx++;
        this.speakCurrent();
      } else {
        const finished = this.pageIndex;
        this.onPageDone(finished);
      }
    };
    utter.onerror = () => {
      if (!this.paused) {
        this.speaking = false;
        this.emit();
      }
    };
    window.speechSynthesis.speak(utter);
  }
}

/**
 * Plays a gentle, pleasant 2-tone Web Audio chime when Pomodoro finishes.
 */
export function playGentleChime() {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    const ctx = new AudioCtx();
    const notes = [523.25, 659.25, 783.99];
    notes.forEach((freq, i) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.value = freq;
      const start = ctx.currentTime + i * 0.16;
      gain.gain.setValueAtTime(0.001, start);
      gain.gain.exponentialRampToValueAtTime(0.14, start + 0.04);
      gain.gain.exponentialRampToValueAtTime(0.0001, start + 0.65);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(start);
      osc.stop(start + 0.7);
    });
    window.setTimeout(() => {
      ctx.close().catch(() => {});
    }, 1000);
  } catch {
    // Ignore audio context restriction errors
  }
}
