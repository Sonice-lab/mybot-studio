import { useEffect, useState } from 'react';

// 백엔드 연결 확인용 화면. GET /api/health 응답의 status 값을 보여 줍니다
function App() {
  const [health, setHealth] = useState('확인 중...');

  useEffect(() => {
    fetch('/api/health')
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json() as Promise<{ status: string }>;
      })
      .then((data) => setHealth(data.status))
      .catch((e: Error) => setHealth(`연결 실패 (${e.message})`));
  }, []);

  return (
    <main>
      <h1>프로젝트 뼈대</h1>
      <p>/api/health: {health}</p>
    </main>
  );
}

export default App;
