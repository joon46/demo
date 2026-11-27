package com.example.demo.service;

import com.example.demo.domain.Board;
import com.example.demo.repository.BoardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class BoardService {

    private final BoardRepository boardRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // 게시글별 실패 횟수 및 잠금 만료 시간 저장 (인메모리 캐시)
    private final Map<Long, Integer> failCountMap = new ConcurrentHashMap<>();
    private final Map<Long, LocalDateTime> lockUntilMap = new ConcurrentHashMap<>();

    private static final int MAX_ATTEMPTS = 5;
    private static final int LOCK_MINUTES = 1;

    // 1. 글 작성
    public Board saveBoard(Board board) {
        String encodedPassword = passwordEncoder.encode(board.getPassword());
        board.setPassword(encodedPassword);
        return boardRepository.save(board);
    }

    // 2. 글 목록 조회
    public List<Board> findAllBoards() {
        return boardRepository.findAll();
    }

    // 3. 글 상세 조회
    public Board findBoardById(Long id) {
        return boardRepository.findById(id).orElse(null);
    }

    // 4. 글 삭제 (결과 상태 문자열 반환: "SUCCESS", "LOCKED", "FORBIDDEN")
    public String deleteBoardWithRateLimit(Long id, String requestWriter, String rawPassword) {
        // ① 현재 잠금 상태인지 먼저 확인 (BCrypt 연산 전 조기 차단으로 CPU 부하 방지)
        LocalDateTime lockUntil = lockUntilMap.get(id);
        if (lockUntil != null && LocalDateTime.now().isBefore(lockUntil)) {
            return "LOCKED";
        } else if (lockUntil != null) {
            // 잠금 시간이 지났다면 초기화
            lockUntilMap.remove(id);
            failCountMap.remove(id);
        }

        Board board = boardRepository.findById(id).orElse(null);
        if (board == null) {
            return "FORBIDDEN";
        }

        // ② 작성자 및 비밀번호 검증
        if (!board.getWriter().equals(requestWriter)
                || !passwordEncoder.matches(rawPassword, board.getPassword())) {
            
            int currentFails = failCountMap.getOrDefault(id, 0) + 1;
            failCountMap.put(id, currentFails);

            // 5회 이상 실패 시 1분 잠금 설정
            if (currentFails >= MAX_ATTEMPTS) {
                lockUntilMap.put(id, LocalDateTime.now().plusMinutes(LOCK_MINUTES));
                return "LOCKED";
            }
            return "FORBIDDEN";
        }

        // ③ 검증 성공 시 실패 기록 삭제 후 게시글 삭제
        failCountMap.remove(id);
        lockUntilMap.remove(id);
        boardRepository.deleteById(id);
        return "SUCCESS";
    }
}