package com.cnblue.blueaiagent.demo.invoke;

public interface TestApiKey {
    String API_KEY = System.getenv("SPRING_AI_DASHSCOPE_API_KEY");
}
