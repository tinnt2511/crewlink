package vn.crewlink.graph.internal;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Query;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionCallback;
import org.neo4j.driver.TransactionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bọc {@link Driver} để ghi log mọi câu Cypher (kèm tham số và thời gian chạy) ở một chỗ duy nhất, không cần sửa từng projector/service.
 * Bật bằng {@code logging.level.vn.crewlink.graph.cypher=DEBUG}; mặc định tắt và chỉ tốn một lần kiểm tra mức log mỗi câu lệnh.
 * Phủ {@code tx.run} trong {@code executeRead/executeWrite/executeWriteWithoutResult} và {@code session.run}.
 */
final class CypherLogging {
	private static final Logger log = LoggerFactory.getLogger("vn.crewlink.graph.cypher");

	private CypherLogging() {}

	static Driver wrap(Driver driver) {
		return proxy(Driver.class, driver, (method, result) -> result instanceof Session s ? wrapSession(s) : result);
	}

	private static Session wrapSession(Session session) {
		return (Session) Proxy.newProxyInstance(Session.class.getClassLoader(), new Class<?>[] { Session.class }, (proxy, method, args) -> {
			Object[] actual = args;
			if (args != null && method.getName().startsWith("execute")) {
				actual = args.clone();
				for (int i = 0; i < actual.length; i++) {
					if (actual[i] instanceof TransactionCallback<?> cb) actual[i] = (TransactionCallback<Object>) tx -> cb.execute(wrapTx(tx));
					else if (actual[i] instanceof Consumer<?> c) actual[i] = (Consumer<TransactionContext>) tx -> ((Consumer<TransactionContext>) c).accept(wrapTx(tx));
				}
			}
			if (method.getName().equals("run") && args != null) return timed(method, session, args, queryText(args), params(args));
			return invoke(method, session, actual);
		});
	}

	private static TransactionContext wrapTx(TransactionContext tx) {
		return (TransactionContext) Proxy.newProxyInstance(TransactionContext.class.getClassLoader(), new Class<?>[] { TransactionContext.class },
				(proxy, method, args) -> method.getName().equals("run") && args != null ? timed(method, tx, args, queryText(args), params(args)) : invoke(method, tx, args));
	}

	private static Object timed(Method method, Object target, Object[] args, String cypher, Object params) throws Throwable {
		if (!log.isDebugEnabled()) return invoke(method, target, args);
		long start = System.nanoTime();
		try {
			return invoke(method, target, args);
		}
		finally {
			log.debug("Cypher [{} ms] {} {}", (System.nanoTime() - start) / 1_000_000, cypher.replaceAll("\\s+", " ").strip(), params == null ? "" : params);
		}
	}

	private static String queryText(Object[] args) {
		return args[0] instanceof Query q ? q.text() : String.valueOf(args[0]);
	}

	private static Object params(Object[] args) {
		if (args[0] instanceof Query q) return q.parameters().asMap();
		return args.length > 1 ? args[1] : null;
	}

	private interface ResultMapper { Object map(Method method, Object result); }

	private static <T> T proxy(Class<T> type, T target, ResultMapper mapper) {
		InvocationHandler handler = (proxy, method, args) -> mapper.map(method, invoke(method, target, args));
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
	}

	private static Object invoke(Method method, Object target, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		}
		catch (InvocationTargetException ex) {
			throw ex.getCause();
		}
	}
}
