package com.ShinKaruma.conciergerie.network;

import android.content.Context;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;


public class APIClient {

    private static final String BASE_URL = "http://192.168.3.128:8080/api/";

    private static final TokenRefreshService REFRESH = new TokenRefreshService(AuthApiClient.getInstance());

    public static APIInterface createApi(Context context) {
        SessionManager sessionManager = SessionManager.getInstance(context);
        AuthInterceptor interceptor = new AuthInterceptor(sessionManager, REFRESH);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Request original = chain.request();

                    Request request = original.newBuilder()
                            .header("Accept", "application/json")
                            .method(original.method(), original.body())
                            .build();

                    return chain.proceed(request);
                })
                .addInterceptor(interceptor)
                .build();

        return new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(GsonConverterFactory.create())
                .client(client)
                .build()
                .create(APIInterface.class);
    }

}
