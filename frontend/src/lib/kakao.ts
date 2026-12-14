const SDK_URL = 'https://dapi.kakao.com/v2/maps/sdk.js';

let loading: Promise<typeof kakao> | null = null;

export function loadKakaoMaps(): Promise<typeof kakao> {
  loading ??= new Promise<typeof kakao>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = `${SDK_URL}?appkey=${import.meta.env.VITE_KAKAO_MAP_KEY}&libraries=services&autoload=false`;
    script.onload = () => {
      try {
        kakao.maps.load(() => resolve(kakao));
      } catch (error) {
        reject(error instanceof Error ? error : new Error('카카오 지도 SDK를 시작하지 못했어요'));
      }
    };
    script.onerror = () => reject(new Error('카카오 지도 SDK를 불러오지 못했어요'));
    document.head.append(script);
  }).catch((error: unknown) => {
    loading = null;
    throw error;
  });
  return loading;
}
