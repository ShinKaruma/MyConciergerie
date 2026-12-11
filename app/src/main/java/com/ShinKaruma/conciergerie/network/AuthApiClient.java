package com.ShinKaruma.conciergerie.network;

import com.ShinKaruma.conciergerie.BuildConfig;

import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class AuthApiClient {


    private static Retrofit retrofit;

    private void AuthApiClient() {
    }

    public static AuthApi getInstance() {
        if (retrofit == null) {
            retrofit = new Retrofit.Builder()
                    .baseUrl(BuildConfig.API_BASE_URL)
                    .client(new OkHttpClient.Builder().build()) // SANS interceptor
                    .addConverterFactory(GsonConverterFactory.create())
                    .build();
        }
        return retrofit.create(AuthApi.class);
    }
}
