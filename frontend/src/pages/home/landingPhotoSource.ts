import avif1200 from '../../assets/wanju-rice-field-1200.avif';
import avif1920 from '../../assets/wanju-rice-field-1920.avif';
import avif768 from '../../assets/wanju-rice-field-768.avif';

export const LANDING_PHOTO = {
  type: 'image/avif',
  srcSet: `${avif768} 768w, ${avif1200} 1200w, ${avif1920} 1920w`,
  sizes: '(max-width: 599px) 100vw, 54rem',
};
