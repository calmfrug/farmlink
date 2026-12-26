import { SiteFooter } from '../../components/SiteFooter';
import { usePageTitle } from '../../lib/pageTitle';
import { SiteFrame } from '../../routes/SiteFrame';
import { CropCalendar } from './CropCalendar';
import { LandingHire } from './LandingHire';
import { LandingJobs } from './LandingJobs';
import { LandingPhoto } from './LandingPhoto';
import { LandingSearch } from './LandingSearch';

export function LandingPage() {
  usePageTitle('우리 동네 농가 일자리');
  return (
    <SiteFrame>
      <article className="landing">
        <section aria-labelledby="landing-title" className="landing-first">
          <header>
            <h1 id="landing-title">
              우리 동네 <br />
              농가 일자리
            </h1>
            <p>몇 시간만 하는 일도, 며칠 이어지는 일도 있어요.</p>
            <LandingSearch />
          </header>
          <LandingPhoto />
        </section>
        <LandingJobs />
        <CropCalendar />
        <LandingHire />
      </article>
      <SiteFooter hasLinks />
    </SiteFrame>
  );
}
