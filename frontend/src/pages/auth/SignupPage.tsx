export function SignupPage() {
  return (
    <form aria-label="가입">
      <label>
        이메일
        <input />
      </label>
      <label>
        비밀번호
        <input />
      </label>
      <label>
        이름
        <input />
      </label>
      <label>
        연락처
        <input />
      </label>
      <label>
        지역 (선택)
        <select />
      </label>
      <label>
        <input type="checkbox" />
        이용약관에 동의합니다 (필수)
      </label>
      <label>
        <input type="checkbox" />
        개인정보 수집·이용에 동의합니다 (필수)
      </label>
      <button type="button">내용 보기</button>
      <button type="button">내용 보기</button>
      <button type="button">가입하기</button>
    </form>
  );
}
