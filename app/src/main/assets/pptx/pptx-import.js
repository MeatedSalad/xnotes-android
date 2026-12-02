import { PptxViewer, RECOMMENDED_ZIP_LIMITS } from './pptx-renderer.js';

const root = document.getElementById('slide-root');
const CHUNK_SIZE = 128 * 1024;
const PNG_CHUNK_SIZE = 96 * 1024;
const MAX_OUTPUT_EDGE = 2560;
let viewer = null;
let slideCount = 0;

function nextFrame() {
  return new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
}

async function rasterizeSlide(slide, rect, index) {
  const svgNamespace = 'http://www.w3.org/2000/svg';
  const htmlNamespace = 'http://www.w3.org/1999/xhtml';
  const svg = document.createElementNS(svgNamespace, 'svg');
  svg.setAttribute('width', String(rect.width));
  svg.setAttribute('height', String(rect.height));
  svg.setAttribute('viewBox', `0 0 ${rect.width} ${rect.height}`);

  const foreign = document.createElementNS(svgNamespace, 'foreignObject');
  foreign.setAttribute('width', String(rect.width));
  foreign.setAttribute('height', String(rect.height));
  const wrapper = document.createElementNS(htmlNamespace, 'div');
  wrapper.setAttribute('xmlns', htmlNamespace);
  wrapper.style.cssText = `width:${rect.width}px;height:${rect.height}px;overflow:hidden;position:relative`;
  wrapper.appendChild(slide.cloneNode(true));
  foreign.appendChild(wrapper);
  svg.appendChild(foreign);

  const markup = new XMLSerializer().serializeToString(svg);
  const image = new Image();
  await new Promise((resolve, reject) => {
    image.onload = resolve;
    image.onerror = () => reject(new Error(`Slide ${index + 1} could not be rasterized.`));
    image.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(markup)}`;
  });

  const ratio = Math.min(window.devicePixelRatio || 1, MAX_OUTPUT_EDGE / Math.max(rect.width, rect.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.ceil(rect.width * ratio));
  canvas.height = Math.max(1, Math.ceil(rect.height * ratio));
  const context = canvas.getContext('2d', { alpha: false });
  if (!context) throw new Error('The slide could not be converted to an image.');
  context.fillStyle = '#ffffff';
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.drawImage(image, 0, 0, canvas.width, canvas.height);

  const encoded = canvas.toDataURL('image/png').slice('data:image/png;base64,'.length);
  window.XNotesNative.beginPngSlide(index, canvas.width, canvas.height, encoded.length);
  for (let offset = 0; offset < encoded.length; offset += PNG_CHUNK_SIZE) {
    window.XNotesNative.appendPngSlide(index, offset, encoded.slice(offset, offset + PNG_CHUNK_SIZE));
  }
  window.XNotesNative.finishPngSlide(index, encoded.length);
}

async function readPresentation(size) {
  if (!Number.isSafeInteger(size) || size < 4 || size > 128 * 1024 * 1024) {
    throw new Error('This presentation is empty or larger than the 128 MB import limit.');
  }
  const bytes = new Uint8Array(size);
  for (let offset = 0; offset < size; offset += CHUNK_SIZE) {
    const count = Math.min(CHUNK_SIZE, size - offset);
    const encoded = window.XNotesNative.readDocumentChunk(offset, count);
    if (!encoded) throw new Error('The presentation could not be read completely.');
    const binary = atob(encoded);
    if (binary.length !== count) throw new Error('The presentation could not be read completely.');
    for (let index = 0; index < count; index++) bytes[offset + index] = binary.charCodeAt(index);
    if (offset === 0 || offset % (CHUNK_SIZE * 8) === 0) await new Promise(resolve => setTimeout(resolve, 0));
  }
  return bytes.buffer;
}

async function renderSlide(index) {
  if (!viewer || index < 0 || index >= slideCount) return;
  try {
    root.replaceChildren();
    await viewer.renderSlide(index);
    await nextFrame();
    const slide = root.querySelector('[data-slide-index]') || root.firstElementChild;
    if (!slide) throw new Error(`Slide ${index + 1} could not be rendered.`);
    const rect = slide.getBoundingClientRect();
    if (rect.width < 1 || rect.height < 1) throw new Error(`Slide ${index + 1} has no visible content.`);
    await rasterizeSlide(slide, rect, index);
  } catch (error) {
    window.XNotesNative.onError(error?.message || 'This presentation could not be rendered.');
  }
}

window.XNotesPptx = {
  async start(size) {
    try {
      const buffer = await readPresentation(Number(size));
      viewer = await PptxViewer.open(buffer, root, {
        zipLimits: RECOMMENDED_ZIP_LIMITS,
        externalMedia: 'block',
        lazySlides: true,
        lazyMedia: true,
        pdfjs: false,
        renderMode: 'slide',
      });
      slideCount = viewer.presentationData?.slides?.length || viewer.slideCount || 0;
      if (!slideCount) throw new Error('No slides were found in this PowerPoint file.');
      if (slideCount > 200) throw new Error('This presentation has more than 200 slides. Split it into smaller files and try again.');
      window.XNotesNative.onDeckLoaded(slideCount);
      await renderSlide(0);
    } catch (error) {
      window.XNotesNative.onError(error?.message || 'This PowerPoint file could not be opened.');
    }
  },
  async nextSlide(index) { await renderSlide(index); },
  slideSaved(index) {
    if (index + 1 < slideCount) void renderSlide(index + 1);
    else {
      try { viewer?.destroy(); } catch (_) { /* best-effort cleanup */ }
      viewer = null;
      window.XNotesNative.onAllSlidesSaved(slideCount);
    }
  },
};
