const SDK_URL = 'https://dapi.kakao.com/v2/maps/sdk.js';

export const KAKAO_TIMEOUT_MS = 15000;

let loading: Promise<typeof kakao> | null = null;

export function loadKakaoMaps(): Promise<typeof kakao> {
  if (loading !== null) {
    return loading;
  }
  let timer: ReturnType<typeof setTimeout>;
  const script = document.createElement('script');
  loading = new Promise<typeof kakao>((resolve, reject) => {
    timer = setTimeout(
      () => reject(new Error('카카오 지도 SDK가 시간 안에 준비되지 않았어요')),
      KAKAO_TIMEOUT_MS,
    );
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
  })
    .catch((error: unknown) => {
      loading = null;
      script.onload = null;
      script.onerror = null;
      // SDK는 본체를 받다 실패한 상태를 두 전역에 남기고, 남아 있으면 다시 넣어도 본체를 받지 않는다.
      Reflect.deleteProperty(window, 'kakao');
      Reflect.deleteProperty(window, 'daum');
      throw error;
    })
    .finally(() => clearTimeout(timer));
  return loading;
}
