export function LoginPage() {
  return (
    <form aria-label="로그인">
      <label>
        이메일
        <input />
      </label>
      <label>
        비밀번호
        <input type="password" />
      </label>
      <button type="button">로그인</button>
    </form>
  );
}
