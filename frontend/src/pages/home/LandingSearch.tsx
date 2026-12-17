import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useCodes } from '../../api/hooks/useCodes';
import { Button } from '../../components/Button';
import { Input } from '../../components/Input';
import { Select } from '../../components/Select';
import { todayKst } from '../../lib/date';

export function LandingSearch() {
  const navigate = useNavigate();
  const isMobile = useMediaQuery('(max-width: 820px)');
  const regions = useCodes('REGION').data ?? [];
  const crops = useCodes('CROP').data ?? [];
  const [regionCode, setRegionCode] = useState('');
  const [dateFrom, setDateFrom] = useState('');
  const [cropCode, setCropCode] = useState('');

  function submit(event: FormEvent) {
    event.preventDefault();
    const params = new URLSearchParams();
    if (regionCode !== '') {
      params.set('regionCode', regionCode);
    }
    if (dateFrom !== '') {
      params.set('dateFrom', dateFrom);
      params.set('dateTo', dateFrom);
    }
    if (cropCode !== '') {
      params.set('cropCode', cropCode);
    }
    const query = params.toString();
    void navigate(query === '' ? '/jobs' : `/jobs?${query}`);
  }

  return (
    <form role="search" aria-label="공고 찾기" onSubmit={submit}>
      <Grid columns={isMobile ? 1 : 7} gap={3} align="end">
        <GridSpan columns={isMobile ? 1 : 2}>
          <Select
            label="지역"
            name="regionCode"
            value={regionCode}
            onChange={(event) => setRegionCode(event.target.value)}
          >
            <option value="">전국</option>
            {regions.map((region) => (
              <option key={region.code} value={region.code}>
                {region.codeName}
              </option>
            ))}
          </Select>
        </GridSpan>
        <GridSpan columns={isMobile ? 1 : 2}>
          <Input
            label="작업일"
            name="dateFrom"
            type="date"
            min={todayKst()}
            value={dateFrom}
            onChange={(event) => setDateFrom(event.target.value)}
          />
        </GridSpan>
        <GridSpan columns={isMobile ? 1 : 2}>
          <Select
            label="품목"
            name="cropCode"
            value={cropCode}
            onChange={(event) => setCropCode(event.target.value)}
          >
            <option value="">전체</option>
            {crops.map((item) => (
              <option key={item.code} value={item.code}>
                {item.codeName}
              </option>
            ))}
          </Select>
        </GridSpan>
        <Button type="submit" size="lg" width="100%">
          공고 찾기
        </Button>
      </Grid>
    </form>
  );
}
