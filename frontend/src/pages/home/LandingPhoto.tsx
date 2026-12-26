import avif1200 from '../../assets/wanju-rice-field-1200.avif';
import jpg1200 from '../../assets/wanju-rice-field-1200.jpg';
import avif1920 from '../../assets/wanju-rice-field-1920.avif';
import avif768 from '../../assets/wanju-rice-field-768.avif';
import jpg768 from '../../assets/wanju-rice-field-768.jpg';

const SIZES = '(max-width: 599px) 100vw, 54rem';
const SOURCE =
  'https://commons.wikimedia.org/wiki/File:Wanju_county_(autumn_rice_field_ready_for_harvesting_near_Gui_Lake)..JPG';
const LICENSE = 'https://creativecommons.org/licenses/by-sa/4.0/deed.ko';

export function LandingPhoto() {
  return (
    <figure>
      <picture>
        <source
          type="image/avif"
          srcSet={`${avif768} 768w, ${avif1200} 1200w, ${avif1920} 1920w`}
          sizes={SIZES}
        />
        <img
          src={jpg1200}
          srcSet={`${jpg768} 768w, ${jpg1200} 1200w`}
          sizes={SIZES}
          width={1200}
          height={900}
          alt="산 아래 펼쳐진 가을 논"
          fetchPriority="high"
        />
      </picture>
      <figcaption>
        전북 완주의 가을 논 <a href={SOURCE}>Shamus7792003</a> <a href={LICENSE}>CC BY-SA 4.0</a>
      </figcaption>
    </figure>
  );
}
