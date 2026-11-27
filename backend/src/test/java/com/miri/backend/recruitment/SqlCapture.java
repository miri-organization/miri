package com.miri.backend.recruitment;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Hibernate가 실행한 SQL을 기록한다. 잠금 조회에 조인이 없는지 확인하는 데 쓴다.
 */
public class SqlCapture implements StatementInspector {

	private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

	@Override
	public String inspect(String sql) {
		STATEMENTS.add(sql);
		return sql;
	}

	public static void clear() {
		STATEMENTS.clear();
	}

	public static List<String> statements() {
		return List.copyOf(STATEMENTS);
	}

}
