package com.ragdesk.platform.knowledge.service;

// 검색 결과 1건 (#44). 키워드·의미 검색이 같은 모양으로 돌려줘서 RRF에서 그대로 섞음
// rank는 1부터 (RRF 공식 1/(k+rank)에 그대로 씀)
public record SearchHit(Long chunkId, double score, int rank) {}
