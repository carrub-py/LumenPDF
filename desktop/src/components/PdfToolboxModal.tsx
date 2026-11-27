import React, { useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  Combine,
  FilePlus2,
  Image as ImageIcon,
  RotateCw,
  Scissors,
  Trash2,
  X,
} from 'lucide-react';
import type { PdfDocumentRecord } from '../types/lumen';
import {
  extractPdfPages,
  imagesToPdf,
  mergePdfFiles,
  rotatePdfPages,
} from '../pdf/pdfExportAndTools';
import { parsePageRange } from '../utils/geometry';
import { PDFDocument } from 'pdf-lib';

type ToolTab = 'MERGE' | 'SPLIT' | 'ROTATE' | 'IMAGES';

interface PdfToolboxModalProps {
  libraryDocs: PdfDocumentRecord[];
  onClose: () => void;
  onImportCreatedPdf: (filePath: string, title: string, fileSizeBytes: number) => void;
  onNotify: (msg: string) => void;
}

export const PdfToolboxModal: React.FC<PdfToolboxModalProps> = ({
  libraryDocs,
  onClose,
  onImportCreatedPdf,
  onNotify,
}) => {
  const [tab, setTab] = useState<ToolTab>('MERGE');
  const [busy, setBusy] = useState(false);

  // Merge state
  const [mergeList, setMergeList] = useState<Array<{ filePath: string; title: string }>>([]);

  // Split & Rotate state
  const [selectedSourcePath, setSelectedSourcePath] = useState<string>(libraryDocs[0]?.filePath || '');
  const [selectedSourceTitle, setSelectedSourceTitle] = useState<string>(libraryDocs[0]?.title || '');
  const [selectedPageCount, setSelectedPageCount] = useState<number>(libraryDocs[0]?.pageCount || 0);
  const [rangeSpec, setRangeSpec] = useState('1-3');
  const [rotateAngle, setRotateAngle] = useState<90 | 180 | 270>(90);

  // Images state
  const [images, setImages] = useState<Array<{ filePath: string; name: string; bytes: Uint8Array }>>([]);

  const pickAndLoadSingleSource = async () => {
    const picked = await window.lumenApi.pickPdfs();
    if (!picked[0]) return;
    setSelectedSourcePath(picked[0].filePath);
    setSelectedSourceTitle(picked[0].title);
    try {
      const bytes = await window.lumenApi.readPdfBytes(picked[0].filePath);
      const doc = await PDFDocument.load(bytes, { ignoreEncryption: true });
      setSelectedPageCount(doc.getPageCount());
    } catch {
      setSelectedPageCount(0);
    }
  };

  const handleMerge = async () => {
    if (mergeList.length < 2) return;
    setBusy(true);
    try {
      const byteArrays: Uint8Array[] = [];
      for (const item of mergeList) {
        byteArrays.push(await window.lumenApi.readPdfBytes(item.filePath));
      }
      const mergedBytes = await mergePdfFiles(byteArrays);
      const savedPath = await window.lumenApi.savePdfDialog('LumenPDF_unido.pdf', mergedBytes);
      if (savedPath) {
        const title = savedPath.split(/[\\/]/).pop()?.replace(/\.pdf$/i, '') || 'PDF unido';
        onImportCreatedPdf(savedPath, title, mergedBytes.byteLength);
        onNotify(`PDF unido guardado (${mergeList.length} archivos) y agregado a la biblioteca`);
        onClose();
      }
    } catch (err) {
      onNotify(`Error al unir PDFs: ${(err as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  const handleExtract = async () => {
    if (!selectedSourcePath) return;
    setBusy(true);
    try {
      const bytes = await window.lumenApi.readPdfBytes(selectedSourcePath);
      const srcDoc = await PDFDocument.load(bytes, { ignoreEncryption: true });
      const total = srcDoc.getPageCount();
      const indices = parsePageRange(rangeSpec, total);
      if (indices.length === 0) {
        onNotify(`Ingresá un rango válido entre 1 y ${total} (ej: 1-5, 8, 12)`);
        return;
      }
      const outBytes = await extractPdfPages(bytes, indices);
      const savedPath = await window.lumenApi.savePdfDialog(
        `${selectedSourceTitle || 'documento'}_extracto.pdf`,
        outBytes,
      );
      if (savedPath) {
        const title = savedPath.split(/[\\/]/).pop()?.replace(/\.pdf$/i, '') || 'PDF extraído';
        onImportCreatedPdf(savedPath, title, outBytes.byteLength);
        onNotify(`Se extrajeron ${indices.length} páginas y se agregaron a tu biblioteca`);
        onClose();
      }
    } catch (err) {
      onNotify(`Error al extraer páginas: ${(err as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  const handleRotate = async () => {
    if (!selectedSourcePath) return;
    setBusy(true);
    try {
      const bytes = await window.lumenApi.readPdfBytes(selectedSourcePath);
      const srcDoc = await PDFDocument.load(bytes, { ignoreEncryption: true });
      const total = srcDoc.getPageCount();
      const indices = rangeSpec.trim() ? parsePageRange(rangeSpec, total) : [];
      const outBytes = await rotatePdfPages(bytes, indices, rotateAngle);
      const savedPath = await window.lumenApi.savePdfDialog(
        `${selectedSourceTitle || 'documento'}_rotado.pdf`,
        outBytes,
      );
      if (savedPath) {
        const title = savedPath.split(/[\\/]/).pop()?.replace(/\.pdf$/i, '') || 'PDF rotado';
        onImportCreatedPdf(savedPath, title, outBytes.byteLength);
        onNotify('PDF rotado guardado y agregado a tu biblioteca');
        onClose();
      }
    } catch (err) {
      onNotify(`Error al rotar PDF: ${(err as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  const handleImagesToPdf = async () => {
    if (images.length === 0) return;
    setBusy(true);
    try {
      const outBytes = await imagesToPdf(images);
      const savedPath = await window.lumenApi.savePdfDialog('Imagenes_a_PDF.pdf', outBytes);
      if (savedPath) {
        const title = savedPath.split(/[\\/]/).pop()?.replace(/\.pdf$/i, '') || 'Imágenes PDF';
        onImportCreatedPdf(savedPath, title, outBytes.byteLength);
        onNotify(`PDF creado con ${images.length} imágenes y agregado a tu biblioteca`);
        onClose();
      }
    } catch (err) {
      onNotify(`Error al convertir imágenes: ${(err as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  const moveItem = <T,>(arr: T[], idx: number, dir: -1 | 1): T[] => {
    const target = idx + dir;
    if (target < 0 || target >= arr.length) return arr;
    const copy = [...arr];
    [copy[idx], copy[target]] = [copy[target], copy[idx]];
    return copy;
  };

  const previewCount = selectedPageCount > 0 ? parsePageRange(rangeSpec, selectedPageCount).length : 0;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" style={{ maxWidth: 680 }} onClick={(e) => e.stopPropagation()}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 14 }}>
          <div>
            <h2 style={{ margin: 0, fontSize: 19 }}>Caja de Herramientas PDF</h2>
            <p style={{ margin: '3px 0 0', fontSize: 12.5, color: 'var(--text-muted)' }}>
              100% offline en tu PC — los resultados se guardan donde elijas y se suman a tu biblioteca.
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onClose}>
            <X size={18} />
          </button>
        </div>

        <div style={{ display: 'flex', gap: 8, marginBottom: 18, flexWrap: 'wrap' }}>
          <button type="button" className={`chip ${tab === 'MERGE' ? 'active' : ''}`} onClick={() => setTab('MERGE')}>
            <Combine size={14} /> Unir PDFs
          </button>
          <button type="button" className={`chip ${tab === 'SPLIT' ? 'active' : ''}`} onClick={() => setTab('SPLIT')}>
            <Scissors size={14} /> Extraer / Dividir
          </button>
          <button type="button" className={`chip ${tab === 'ROTATE' ? 'active' : ''}`} onClick={() => setTab('ROTATE')}>
            <RotateCw size={14} /> Rotar páginas
          </button>
          <button type="button" className={`chip ${tab === 'IMAGES' ? 'active' : ''}`} onClick={() => setTab('IMAGES')}>
            <ImageIcon size={14} /> Imágenes a PDF
          </button>
        </div>

        {tab === 'MERGE' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button
                type="button"
                className="btn"
                onClick={async () => {
                  const picked = await window.lumenApi.pickPdfs();
                  if (picked.length > 0) {
                    setMergeList((prev) => [
                      ...prev,
                      ...picked.map((p) => ({ filePath: p.filePath, title: p.title })),
                    ]);
                  }
                }}
              >
                <FilePlus2 size={15} /> Elegir PDFs de la PC
              </button>
              {libraryDocs.length > 0 && (
                <select
                  className="input"
                  style={{ width: 'auto', flex: 1, minWidth: 200 }}
                  value=""
                  onChange={(e) => {
                    const doc = libraryDocs.find((d) => d.id === e.target.value);
                    if (doc) setMergeList((prev) => [...prev, { filePath: doc.filePath, title: doc.title }]);
                  }}
                >
                  <option value="">+ Agregar desde mi Biblioteca...</option>
                  {libraryDocs.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.title} ({d.pageCount} págs)
                    </option>
                  ))}
                </select>
              )}
            </div>

            {mergeList.length === 0 ? (
              <div
                style={{
                  padding: 28,
                  textAlign: 'center',
                  borderRadius: 12,
                  border: '1px dashed var(--border)',
                  color: 'var(--text-muted)',
                  fontSize: 13,
                }}
              >
                Agregá al menos 2 PDFs y ordenalos con las flechas para unirlos en uno solo.
              </div>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6, maxHeight: 260, overflowY: 'auto' }}>
                {mergeList.map((item, idx) => (
                  <div
                    key={`${item.filePath}-${idx}`}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: 8,
                      padding: '8px 12px',
                      borderRadius: 10,
                      background: 'var(--surface-2)',
                    }}
                  >
                    <span style={{ fontSize: 12, color: 'var(--primary)', fontWeight: 700, width: 22 }}>
                      {idx + 1}.
                    </span>
                    <span style={{ flex: 1, fontSize: 13, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                      {item.title}
                    </span>
                    <button type="button" className="icon-btn" style={{ width: 28, height: 28 }} onClick={() => setMergeList((p) => moveItem(p, idx, -1))}>
                      <ArrowUp size={14} />
                    </button>
                    <button type="button" className="icon-btn" style={{ width: 28, height: 28 }} onClick={() => setMergeList((p) => moveItem(p, idx, 1))}>
                      <ArrowDown size={14} />
                    </button>
                    <button
                      type="button"
                      className="icon-btn"
                      style={{ width: 28, height: 28, color: 'var(--danger)' }}
                      onClick={() => setMergeList((p) => p.filter((_, i) => i !== idx))}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 6 }}>
              <button type="button" className="btn" onClick={onClose}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={mergeList.length < 2 || busy}
                onClick={handleMerge}
              >
                {busy ? 'Uniendo...' : `Unir ${mergeList.length} PDFs`}
              </button>
            </div>
          </div>
        )}

        {(tab === 'SPLIT' || tab === 'ROTATE') && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{ display: 'flex', gap: 8 }}>
              <select
                className="input"
                style={{ flex: 1 }}
                value={selectedSourcePath}
                onChange={(e) => {
                  const doc = libraryDocs.find((d) => d.filePath === e.target.value);
                  if (doc) {
                    setSelectedSourcePath(doc.filePath);
                    setSelectedSourceTitle(doc.title);
                    setSelectedPageCount(doc.pageCount);
                  }
                }}
              >
                {libraryDocs.map((d) => (
                  <option key={d.id} value={d.filePath}>
                    {d.title} ({d.pageCount} págs)
                  </option>
                ))}
                {selectedSourcePath && !libraryDocs.some((d) => d.filePath === selectedSourcePath) && (
                  <option value={selectedSourcePath}>
                    {selectedSourceTitle} ({selectedPageCount} págs)
                  </option>
                )}
              </select>
              <button type="button" className="btn" onClick={pickAndLoadSingleSource}>
                Otro PDF...
              </button>
            </div>

            <div>
              <label style={{ display: 'block', fontSize: 12.5, color: 'var(--text-muted)', marginBottom: 6 }}>
                {tab === 'SPLIT'
                  ? `Páginas a extraer (total: ${selectedPageCount || '?'} — ej. 1-5, 8, 12-16):`
                  : `Páginas a rotar (dejá vacío para rotar TODAS las ${selectedPageCount || ''} páginas):`}
              </label>
              <input
                className="input"
                value={rangeSpec}
                onChange={(e) => setRangeSpec(e.target.value)}
                placeholder={tab === 'SPLIT' ? '1-5, 8, 12-15' : 'Vacío = todas (o ej. 2, 4-6)'}
              />
              {tab === 'SPLIT' && selectedPageCount > 0 && (
                <div style={{ fontSize: 12, color: 'var(--primary)', marginTop: 6 }}>
                  Se extraerán {previewCount} página{previewCount === 1 ? '' : 's'}.
                </div>
              )}
            </div>

            {tab === 'ROTATE' && (
              <div style={{ display: 'flex', gap: 8 }}>
                {([90, 180, 270] as const).map((deg) => (
                  <button
                    key={deg}
                    type="button"
                    className={`chip ${rotateAngle === deg ? 'active' : ''}`}
                    onClick={() => setRotateAngle(deg)}
                  >
                    {deg === 90 ? '90° derecha' : deg === 180 ? '180° invertir' : '90° izquierda'}
                  </button>
                ))}
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="btn" onClick={onClose}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={!selectedSourcePath || busy}
                onClick={tab === 'SPLIT' ? handleExtract : handleRotate}
              >
                {busy
                  ? 'Procesando...'
                  : tab === 'SPLIT'
                    ? 'Extraer páginas a PDF'
                    : 'Guardar PDF rotado'}
              </button>
            </div>
          </div>
        )}

        {tab === 'IMAGES' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <button
              type="button"
              className="btn"
              style={{ alignSelf: 'flex-start' }}
              onClick={async () => {
                const picked = await window.lumenApi.pickImages();
                if (picked.length > 0) setImages((prev) => [...prev, ...picked]);
              }}
            >
              <ImageIcon size={15} /> Elegir imágenes PNG / JPG
            </button>

            {images.length === 0 ? (
              <div
                style={{
                  padding: 28,
                  textAlign: 'center',
                  borderRadius: 12,
                  border: '1px dashed var(--border)',
                  color: 'var(--text-muted)',
                  fontSize: 13,
                }}
              >
                Elegí capturas, apuntes escaneados o fotos para convertirlos en un PDF limpio.
              </div>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6, maxHeight: 240, overflowY: 'auto' }}>
                {images.map((img, idx) => (
                  <div
                    key={`${img.filePath}-${idx}`}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: 8,
                      padding: '8px 12px',
                      borderRadius: 10,
                      background: 'var(--surface-2)',
                    }}
                  >
                    <span style={{ fontSize: 12, color: 'var(--primary)', fontWeight: 700, width: 22 }}>
                      {idx + 1}.
                    </span>
                    <span style={{ flex: 1, fontSize: 13, overflow: 'hidden', textOverflow: 'ellipsis' }}>
                      {img.name}
                    </span>
                    <button type="button" className="icon-btn" style={{ width: 28, height: 28 }} onClick={() => setImages((p) => moveItem(p, idx, -1))}>
                      <ArrowUp size={14} />
                    </button>
                    <button type="button" className="icon-btn" style={{ width: 28, height: 28 }} onClick={() => setImages((p) => moveItem(p, idx, 1))}>
                      <ArrowDown size={14} />
                    </button>
                    <button
                      type="button"
                      className="icon-btn"
                      style={{ width: 28, height: 28, color: 'var(--danger)' }}
                      onClick={() => setImages((p) => p.filter((_, i) => i !== idx))}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="btn" onClick={onClose}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={images.length === 0 || busy}
                onClick={handleImagesToPdf}
              >
                {busy ? 'Generando PDF...' : `Crear PDF (${images.length} imág.)`}
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
