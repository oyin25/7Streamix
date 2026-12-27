package org.mayweb.streamix;

import android.app.Activity;
import android.app.UiModeManager;

import android.content.Context;
import android.content.Intent;

import android.content.res.Configuration;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import android.net.Uri;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import android.text.TextUtils;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;

import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

import android.util.Log;

public class LoginActivity extends AppCompatActivity {
	
	private static final int RC_GOOGLE_SIGN_IN =
	9001;
	
	private static final long DEFAULT_PAIRING_POLL_MS =
	3000L;
	
	private LoginBinding binding;
	
	private StreamixAccountApiClient accountApi;
	private GoogleSignInClient googleSignInClient;
	
	private final Handler pairingHandler =
	new Handler(
	Looper.getMainLooper()
	);
	
	private Runnable pairingPollRunnable;
	
	private boolean isTvDevice = false;
	private boolean isSignupMode = false;

	/*
	 * TV normally opens in pairing mode, but viewers who only have an iPhone
	 * or cannot use Streamix phone pairing can sign in with their existing
	 * email/password directly on the television. No new XML IDs are required.
	 */
	private boolean tvPasswordLoginMode = false;
	private boolean tvPasswordUiPrepared = false;
	private TextView tvPasswordLoginButton;
	
	private boolean authRequestRunning = false;
	private boolean pairingRequestRunning = false;
	private boolean pairingPollRunning = false;
	
	private String pairingSessionId = "";
	private String pairingCode = "";
	private String pairingDeepLink = "";
	private String pairingQrUrl = "";
	private String pairingExpiresAt = "";
	private String currentPairingMode = "";
	
	private long pairingPollMs = 3000L;
	
	@Override
	protected void onCreate(
	Bundle savedInstanceState
	) {
		super.onCreate(
		savedInstanceState
		);
		
		binding =
		LoginBinding.inflate(
		getLayoutInflater()
		);
		
		setContentView(
		binding.getRoot()
		);
		
		initializeLogic();
	}
	
	private void initializeLogic() {
		accountApi =
		new StreamixAccountApiClient(
		this
		);
		
		isTvDevice =
		detectTvDevice();
		
		setupSystemBars();
		setupGoogleSignIn();
		setupButtons();
		applyDeviceMode();
		setupTvRemoteNavigation();
		setAuthLoading(
		false
		);
	}
	
	private void setupButtons() {
		binding.btnGoogleLogin
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				startGoogleLogin();
			}
		}
		);
		
		binding.btnLogin
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				handleEmailAuth();
			}
		}
		);
		
		binding.textSignUp
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				if (authRequestRunning) {
					return;
				}

				if (isTvDevice) {
					if (tvPasswordLoginMode) {
						showTvPairingChoices();
					}
					return;
				}
				
				setSignupMode(
				!isSignupMode
				);
			}
		}
		);
		
		binding.textForgotPassword
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				Toast.makeText(
				LoginActivity.this,
				"Password reset will be added to the account flow.",
				Toast.LENGTH_SHORT
				).show();
			}
		}
		);
		
		binding.tvPairCodeCard
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				showTvPairingMode(
				"code"
				);
			}
		}
		);
		
		binding.tvPairQrCard
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				showTvPairingMode(
				"qr"
				);
			}
		}
		);
		
		binding.tvPairBackButton
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				hideTvPairSession();
			}
		}
		);
		
		binding.tvPairRetryButton
		.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				resetPairingSession();
				startTvPairingSession(
				currentPairingMode
				.isEmpty()
				? "code"
				: currentPairingMode
				);
			}
		}
		);
	}
	
	private void applyDeviceMode() {
		if (isTvDevice) {
			ensureTvPasswordLoginChoice();
			showTvPairingChoices();
			
		} else {
			binding.mobileAuthPanel
			.setVisibility(
			View.VISIBLE
			);
			
			binding.tvPairingPanel
			.setVisibility(
			View.GONE
			);
			
			binding.tvPairSessionPanel
			.setVisibility(
			View.GONE
			);
			
			binding.loginTitle
			.setText(
			"Welcome back"
			);
			
			binding.loginSubtitle
			.setText(
			"Sign in once and continue across your Streamix screens."
			);
			
			setSignupMode(
			false
			);
		}
	}

	private void ensureTvPasswordLoginChoice() {
		if (
		!isTvDevice
		|| binding == null
		|| tvPasswordLoginButton != null
		) {
			return;
		}

		if (!(binding.tvPairingPanel instanceof ViewGroup)) {
			return;
		}

		tvPasswordLoginButton =
		new TextView(this);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
			tvPasswordLoginButton.setId(
			View.generateViewId()
			);
		}

		tvPasswordLoginButton.setText(
		"Sign in with email & password"
		);
		tvPasswordLoginButton.setTextColor(
		Color.WHITE
		);
		tvPasswordLoginButton.setTextSize(
		14f
		);
		tvPasswordLoginButton.setTypeface(
		android.graphics.Typeface.DEFAULT,
		android.graphics.Typeface.BOLD
		);
		tvPasswordLoginButton.setGravity(
		Gravity.CENTER
		);
		tvPasswordLoginButton.setPadding(
		tvDp(20),
		tvDp(10),
		tvDp(20),
		tvDp(10)
		);
		tvPasswordLoginButton.setFocusable(true);
		tvPasswordLoginButton.setFocusableInTouchMode(false);
		tvPasswordLoginButton.setClickable(true);
		tvPasswordLoginButton.setBackground(
		createTvPasswordChoiceBackground()
		);

		tvPasswordLoginButton.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				showTvPasswordLoginMode();
			}
		}
		);

		ViewGroup parent =
		(ViewGroup) binding.tvPairingPanel;

		ViewGroup.LayoutParams rawParams;

		if (parent instanceof LinearLayout) {
			LinearLayout.LayoutParams params =
			new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			tvDp(52)
			);
			params.topMargin = tvDp(14);
			rawParams = params;
		} else {
			rawParams =
			new ViewGroup.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			tvDp(52)
			);
		}

		parent.addView(
		tvPasswordLoginButton,
		rawParams
		);

		prepareTvFocusable(
		tvPasswordLoginButton,
		14
		);
	}

	private GradientDrawable createTvPasswordChoiceBackground() {
		GradientDrawable drawable =
		new GradientDrawable();
		drawable.setShape(
		GradientDrawable.RECTANGLE
		);
		drawable.setCornerRadius(
		tvDp(14)
		);
		drawable.setColor(
		Color.parseColor("#D916191E")
		);
		drawable.setStroke(
		tvDp(1),
		Color.parseColor("#41464F")
		);
		return drawable;
	}

	private void showTvPairingChoices() {
		if (!isTvDevice || binding == null) {
			return;
		}

		tvPasswordLoginMode = false;
		stopPairingPolling();

		binding.mobileAuthPanel.setVisibility(
		View.GONE
		);
		binding.tvPairSessionPanel.setVisibility(
		View.GONE
		);
		binding.tvPairingPanel.setVisibility(
		View.VISIBLE
		);

		binding.loginTitle.setText(
		"Connect your TV"
		);
		binding.loginSubtitle.setText(
		"Pair from your phone, or sign in directly with your Streamix password."
		);

		binding.tvPairCodeCard.post(
		new Runnable() {
			@Override
			public void run() {
				if (
				binding != null
				&& !tvPasswordLoginMode
				) {
					binding.tvPairCodeCard.requestFocus();
				}
			}
		}
		);
	}

	private void showTvPasswordLoginMode() {
		if (
		!isTvDevice
		|| binding == null
		|| authRequestRunning
		) {
			return;
		}

		stopPairingPolling();
		tvPasswordLoginMode = true;
		isSignupMode = false;

		binding.tvPairingPanel.setVisibility(
		View.GONE
		);
		binding.tvPairSessionPanel.setVisibility(
		View.GONE
		);
		binding.mobileAuthPanel.setVisibility(
		View.VISIBLE
		);

		/* TV password mode is login-only. */
		binding.btnGoogleLogin.setVisibility(
		View.GONE
		);
		setOptionalViewVisibility(
		"authDivider",
		View.GONE
		);
		binding.editName.setVisibility(
		View.GONE
		);
		binding.textForgotPassword.setVisibility(
		View.GONE
		);
		binding.signupLead.setVisibility(
		View.VISIBLE
		);
		binding.textSignUp.setVisibility(
		View.VISIBLE
		);

		binding.loginButtonText.setText(
		"Sign in"
		);
		binding.signupLead.setText(
		"Prefer phone pairing? "
		);
		binding.textSignUp.setText(
		"Use pairing"
		);

		binding.loginTitle.setText(
		"Sign in on this TV"
		);
		binding.loginSubtitle.setText(
		"Use the email and password already connected to your Streamix account."
		);

		prepareTvPasswordLoginUi();

		binding.editEmail.post(
		new Runnable() {
			@Override
			public void run() {
				if (
				binding != null
				&& tvPasswordLoginMode
				) {
					binding.editEmail.requestFocus();
				}
			}
		}
		);
	}

	private void prepareTvPasswordLoginUi() {
		if (
		tvPasswordUiPrepared
		|| binding == null
		) {
			return;
		}

		tvPasswordUiPrepared = true;

		prepareTvPasswordField(
		binding.editEmail,
		12
		);
		prepareTvPasswordField(
		binding.editPassword,
		12
		);
		prepareTvFocusable(
		binding.btnLogin,
		12
		);

		binding.textSignUp.setFocusable(true);
		binding.textSignUp.setFocusableInTouchMode(false);

		binding.editEmail.setNextFocusDownId(
		binding.editPassword.getId()
		);
		binding.editPassword.setNextFocusUpId(
		binding.editEmail.getId()
		);
		binding.editPassword.setNextFocusDownId(
		binding.btnLogin.getId()
		);
		binding.btnLogin.setNextFocusUpId(
		binding.editPassword.getId()
		);
		binding.btnLogin.setNextFocusDownId(
		binding.textSignUp.getId()
		);
		binding.textSignUp.setNextFocusUpId(
		binding.btnLogin.getId()
		);
	}

	private void prepareTvPasswordField(
	final View view,
	final int radiusDp
	) {
		if (view == null) {
			return;
		}

		view.setFocusable(true);
		view.setFocusableInTouchMode(false);

		final Drawable normalBackground =
		view.getBackground();

		view.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(
			View focusedView,
			boolean hasFocus
			) {
				if (hasFocus) {
					GradientDrawable focused =
					new GradientDrawable();
					focused.setShape(
					GradientDrawable.RECTANGLE
					);
					focused.setCornerRadius(
					tvDp(radiusDp)
					);
					focused.setColor(
					Color.parseColor("#E3181C21")
					);
					focused.setStroke(
					tvDp(2),
					Color.parseColor("#D5EA32")
					);
					focusedView.setBackground(
					focused
					);
				} else {
					focusedView.setBackground(
					normalBackground
					);
				}
			}
		}
		);
	}

	private void setOptionalViewVisibility(
	String idName,
	int visibility
	) {
		if (
		idName == null
		|| idName.trim().isEmpty()
		) {
			return;
		}

		int id =
		getResources().getIdentifier(
		idName,
		"id",
		getPackageName()
		);

		if (id == 0) {
			return;
		}

		View optional =
		findViewById(id);

		if (optional != null) {
			optional.setVisibility(
			visibility
			);
		}
	}

	private void setSignupMode(
	boolean signup
	) {
		isSignupMode =
		signup;
		
		binding.editName
		.setVisibility(
		signup
		? View.VISIBLE
		: View.GONE
		);
		
		binding.loginButtonText
		.setText(
		signup
		? "Create account"
		: "Sign in"
		);
		
		binding.signupLead
		.setText(
		signup
		? "Already have an account? "
		: "New to Streamix? "
		);
		
		binding.textSignUp
		.setText(
		signup
		? "Sign in"
		: "Create account"
		);
		
		if (signup) {
			binding.editName
			.requestFocus();
		}
	}
	
	private void handleEmailAuth() {
		if (
		(isTvDevice && !tvPasswordLoginMode)
		|| authRequestRunning
		|| pairingRequestRunning
		) {
			return;
		}

		/* Television supports sign-in only, not account creation. */
		if (isTvDevice) {
			isSignupMode = false;
		}
		
		String name =
		binding.editName
		.getText()
		.toString()
		.trim();
		
		String email =
		binding.editEmail
		.getText()
		.toString()
		.trim();
		
		String password =
		binding.editPassword
		.getText()
		.toString();
		
		if (
		isSignupMode
		&& name.isEmpty()
		) {
			showMessage(
			"Enter your name."
			);
			
			binding.editName
			.requestFocus();
			
			return;
		}
		
		if (
		email.isEmpty()
		|| !email.contains("@")
		) {
			showMessage(
			"Enter a valid email address."
			);
			
			binding.editEmail
			.requestFocus();
			
			return;
		}
		
		if (password.length() < 8) {
			showMessage(
			"Password must be at least 8 characters."
			);
			
			binding.editPassword
			.requestFocus();
			
			return;
		}
		
		setAuthLoading(
		true
		);
		
		StreamixAccountApiClient.Callback<JSONObject> callback =
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(
			JSONObject result
			) {
				setAuthLoading(
				false
				);

				if (isTvDevice) {
					/* Match pairing: hydrate a usable profile before opening Home. */
					ensureTvPrimaryProfile();
				} else {
					finishLoginSuccess();
				}
			}
			
			@Override
			public void onError(
			String error
			) {
				setAuthLoading(
				false
				);
				
				showMessage(
				error != null
				? error
				: "Unable to sign in."
				);
			}
		};
		
		if (isSignupMode) {
			accountApi.register(
			name,
			email,
			password,
			callback
			);
			
		} else {
			accountApi.login(
			email,
			password,
			callback
			);
		}
	}
	
	private void setupGoogleSignIn() {
		GoogleSignInOptions options =
		new GoogleSignInOptions.Builder(
		GoogleSignInOptions.DEFAULT_SIGN_IN
		)
		.requestEmail()
		.requestProfile()
		.requestIdToken(
		ApiConfig.GOOGLE_WEB_CLIENT_ID
		)
		.build();
		
		googleSignInClient =
		GoogleSignIn.getClient(
		this,
		options
		);
	}
	
	private void startGoogleLogin() {
		if (
		isTvDevice
		|| authRequestRunning
		|| pairingRequestRunning
		) {
			return;
		}
		
		if (googleSignInClient == null) {
			setupGoogleSignIn();
		}
		
		setAuthLoading(
		true
		);
		
		binding.googleButtonText
		.setText(
		"Opening Google…"
		);
		
		try {
			startActivityForResult(
			googleSignInClient
			.getSignInIntent(),
			RC_GOOGLE_SIGN_IN
			);
			
		} catch (Exception e) {
			setAuthLoading(
			false
			);
			
			showMessage(
			"Unable to open Google sign-in."
			);
		}
	}
	
	@Override
	protected void onActivityResult(
	int requestCode,
	int resultCode,
	Intent data
	) {
		super.onActivityResult(
		requestCode,
		resultCode,
		data
		);
		
		if (
		requestCode
		!= RC_GOOGLE_SIGN_IN
		) {
			return;
		}
		
		Task<GoogleSignInAccount> task =
		GoogleSignIn
		.getSignedInAccountFromIntent(
		data
		);
		
		try {
			GoogleSignInAccount account =
			task.getResult(
			ApiException.class
			);
			
			if (
			account == null
			|| TextUtils.isEmpty(
			account.getIdToken()
			)
			) {
				setAuthLoading(
				false
				);
				
				showMessage(
				"Google sign-in did not return an ID token."
				);
				
				return;
			}
			
			accountApi.loginWithGoogle(
			account.getIdToken(),
			new StreamixAccountApiClient.Callback<JSONObject>() {
				@Override
				public void onSuccess(
				JSONObject result
				) {
					setAuthLoading(
					false
					);
					
					finishLoginSuccess();
				}
				
				@Override
				public void onError(
				String error
				) {
					setAuthLoading(
					false
					);
					
					showMessage(
					error
					);
				}
			}
			);
			
		} catch (ApiException e) {
			setAuthLoading(
			false
			);
			
			if (e.getStatusCode() == 12501) {
				showMessage(
				"Google sign-in cancelled."
				);
				
			} else {
				showMessage(
				"Google sign-in failed: "
				+ e.getStatusCode()
				);
			}
		}
	}
	
	private void setAuthLoading(
	boolean loading
	) {
		authRequestRunning =
		loading;
		
		binding.btnGoogleLogin
		.setEnabled(
		!loading
		);
		
		binding.btnLogin
		.setEnabled(
		!loading
		);
		
		binding.textSignUp
		.setEnabled(
		!loading
		);
		
		binding.textForgotPassword
		.setEnabled(
		!loading
		);
		
		binding.btnGoogleLogin
		.setAlpha(
		loading
		? 0.55f
		: 1f
		);
		
		binding.btnLogin
		.setAlpha(
		loading
		? 0.55f
		: 1f
		);
		
		binding.loginButtonText
		.setText(
		loading
		? "Please wait…"
		: (
		isSignupMode
		? "Create account"
		: "Sign in"
		)
		);
		
		binding.googleButtonText
		.setText(
		loading
		? "Please wait…"
		: "Continue with Google"
		);

		if (tvPasswordLoginButton != null) {
			tvPasswordLoginButton.setEnabled(!loading);
			tvPasswordLoginButton.setAlpha(loading ? 0.55f : 1f);
		}
	}
	

	// ============================================================
	// ANDROID TV REMOTE / FOCUS
	// ============================================================

	private void setupTvRemoteNavigation() {
		if (!isTvDevice || binding == null) {
			return;
		}

		binding.tvPairCodeCard.setNextFocusLeftId(
		binding.tvPairCodeCard.getId()
		);
		binding.tvPairCodeCard.setNextFocusRightId(
		binding.tvPairQrCard.getId()
		);

		binding.tvPairQrCard.setNextFocusLeftId(
		binding.tvPairCodeCard.getId()
		);
		binding.tvPairQrCard.setNextFocusRightId(
		binding.tvPairQrCard.getId()
		);

		if (tvPasswordLoginButton != null) {
			binding.tvPairCodeCard.setNextFocusDownId(
			tvPasswordLoginButton.getId()
			);
			binding.tvPairQrCard.setNextFocusDownId(
			tvPasswordLoginButton.getId()
			);
			tvPasswordLoginButton.setNextFocusUpId(
			binding.tvPairCodeCard.getId()
			);
		}

		binding.tvPairBackButton.setNextFocusUpId(
		binding.tvPairBackButton.getId()
		);

		binding.tvPairRetryButton.setNextFocusUpId(
		binding.tvPairBackButton.getId()
		);
		binding.tvPairRetryButton.setNextFocusDownId(
		binding.tvPairRetryButton.getId()
		);

		/*
		 * TV focus stays physically still. No zoom animation.
		 * Streamix lime border + subtle dark-lime fill shows focus.
		 */
		prepareTvFocusable(
		binding.tvPairCodeCard,
		16
		);

		prepareTvFocusable(
		binding.tvPairQrCard,
		16
		);

		prepareTvFocusable(
		binding.tvPairBackButton,
		12
		);

		prepareTvFocusable(
		binding.tvPairRetryButton,
		12
		);
	}

	private void prepareTvFocusable(
	final View view,
	final int radiusDp
	) {
		if (view == null) {
			return;
		}

		view.setFocusable(true);
		view.setFocusableInTouchMode(false);
		view.setClickable(true);

		final Drawable normalBackground =
		view.getBackground();

		view.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(
			View focusedView,
			boolean hasFocus
			) {
				if (hasFocus) {
					GradientDrawable focused =
					new GradientDrawable();

					focused.setShape(
					GradientDrawable.RECTANGLE
					);

					focused.setCornerRadius(
					tvDp(radiusDp)
					);

					focused.setColor(
					Color.parseColor("#241B2109")
					);

					focused.setStroke(
					tvDp(2),
					Color.parseColor("#D5EA32")
					);

					focusedView.setBackground(
					focused
					);

					focusedView.setAlpha(
					1f
					);

				} else {
					focusedView.setBackground(
					normalBackground
					);

					focusedView.setAlpha(
					0.96f
					);
				}
			}
		}
		);
	}

	private int tvDp(
	int value
	) {
		return Math.round(
		value
		* getResources()
		.getDisplayMetrics()
		.density
		);
	}

	// ============================================================
	// TV PAIRING
	// ============================================================
	
	private void showTvPairingMode(
	String mode
	) {
		if (!isTvDevice) {
			return;
		}
		
		currentPairingMode =
		"qr".equalsIgnoreCase(mode)
		? "qr"
		: "code";
		
		binding.tvPairingPanel
		.setVisibility(
		View.GONE
		);
		
		binding.tvPairSessionPanel
		.setVisibility(
		View.VISIBLE
		);

		binding.tvPairBackButton.post(
		new Runnable() {
			@Override
			public void run() {
				if (
				isTvDevice
				&& binding != null
				&& binding.tvPairSessionPanel.getVisibility() == View.VISIBLE
				) {
					binding.tvPairBackButton.requestFocus();
				}
			}
		}
		);
		
		binding.tvPairRetryButton
		.setVisibility(
		View.GONE
		);
		
		binding.tvPairStatus
		.setText(
		"Preparing secure pairing…"
		);
		
		boolean hasSession =
		pairingSessionId != null
		&& !pairingSessionId
		.trim()
		.isEmpty();
		
		boolean hasCredential;
		
		if (
		"qr".equalsIgnoreCase(
		currentPairingMode
		)
		) {
			hasCredential =
			pairingDeepLink != null
			&& !pairingDeepLink
			.trim()
			.isEmpty();
			
		} else {
			hasCredential =
			pairingCode != null
			&& !pairingCode
			.trim()
			.isEmpty();
		}
		
		if (
		!hasSession
		|| !hasCredential
		) {
			resetPairingSession();
			
			startTvPairingSession(
			currentPairingMode
			);
			
		} else {
			renderPairingSession();
			startPairingPolling();
		}
	}
	
	private void startTvPairingSession(
	final String mode
	) {
		if (
		pairingRequestRunning
		|| accountApi == null
		) {
			return;
		}
		
		pairingRequestRunning =
		true;
		
		binding.tvPairRetryButton
		.setVisibility(
		View.GONE
		);
		
		binding.tvPairStatus
		.setText(
		"Creating pairing session…"
		);
		
		final String normalizedMode =
		"qr".equalsIgnoreCase(mode)
		? "qr"
		: "code";
		
		String deviceUid =
		StreamixSession
		.getOrCreateInstallationDeviceId(
		this
		);
		
		accountApi.startTvPairing(
		StreamixSession.getDeviceName(),
		deviceUid,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			
			@Override
			public void onSuccess(
			JSONObject root
			) {
				pairingRequestRunning =
				false;
				
				Log.d(
				"StreamixPairing",
				"Pairing start: "
				+ (
				root != null
				? root.toString()
				: "null"
				)
				);
				
				pairingSessionId =
				findPairingString(
				root,
				"pairing_session_id"
				);
				
				pairingCode =
				findPairingString(
				root,
				"pairing_code"
				);
				
				pairingDeepLink =
				findPairingString(
				root,
				"deep_link"
				);
				
				pairingQrUrl =
				findPairingString(
				root,
				"qr_url"
				);
				
				pairingExpiresAt =
				findPairingString(
				root,
				"expires_at"
				);
				
				int pollSeconds =
				root != null
				? root.optInt(
				"poll_interval_seconds",
				3
				)
				: 3;
				
				if (pollSeconds < 1) {
					pollSeconds = 3;
				}
				
				pairingPollMs =
				pollSeconds * 1000L;
				
				/*
* Every mode needs the server-side
* pairing session ID because polling
* uses it.
*/				
				if (
				pairingSessionId == null
				|| pairingSessionId
				.trim()
				.isEmpty()
				) {
					showPairingFailure(
					"The server did not return a pairing session."
					);
					
					return;
				}
				
				/*
* Code pairing only requires the
* six-digit pairing code.
*/				
				if (
				"code".equals(
				normalizedMode
				)
				&& (
				pairingCode == null
				|| pairingCode
				.trim()
				.isEmpty()
				)
				) {
					showPairingFailure(
					"The server did not return a pairing code."
					);
					
					return;
				}
				
				/*
* QR mode uses the exact deep link
* returned by the backend.
*/				
				if (
				"qr".equals(
				normalizedMode
				)
				&& (
				pairingDeepLink == null
				|| pairingDeepLink
				.trim()
				.isEmpty()
				)
				) {
					showPairingFailure(
					"The server did not return a QR pairing link."
					);
					
					return;
				}
				
				currentPairingMode =
				normalizedMode;
				
				renderPairingSession();
				
				startPairingPolling();
			}
			
			@Override
			public void onError(
			String error
			) {
				pairingRequestRunning =
				false;
				
				Log.e(
				"StreamixPairing",
				"Pairing start failed: "
				+ (
				error != null
				? error
				: "Unknown error"
				)
				);
				
				showPairingFailure(
				error
				);
			}
		}
		);
	}
	
	private void renderPairingSession() {
		boolean qr =
		"qr".equalsIgnoreCase(
		currentPairingMode
		);
		
		binding.tvPairModeTitle
		.setText(
		qr
		? "Scan with your phone"
		: "Enter this code on your phone"
		);
		
		binding.tvPairCodeValue
		.setVisibility(
		qr
		? View.GONE
		: View.VISIBLE
		);
		
		binding.tvPairQrFrame
		.setVisibility(
		qr
		? View.VISIBLE
		: View.GONE
		);
		
		if (qr) {
			
			Bitmap bitmap =
			createPairingQr(
			pairingDeepLink,
			isTvDevice
			? 520
			: 320
			);
			
			if (bitmap != null) {
				binding.tvPairQrImage
				.setImageBitmap(
				bitmap
				);
			}
			
		} else {
			
			binding.tvPairCodeValue
			.setText(
			formatPairingCode(
			pairingCode
			)
			);
		}
		
		binding.tvPairStatus
		.setText(
		"Waiting for your phone…"
		);
		
		if (
		pairingExpiresAt == null
		|| pairingExpiresAt
		.trim()
		.isEmpty()
		) {
			
			binding.tvPairExpiry
			.setText(
			"Open Streamix → My Space → Connect TV"
			);
			
		} else {
			
			binding.tvPairExpiry
			.setText(
			"Open Streamix → My Space → Connect TV"
			+ "\nSession expires "
			+ pairingExpiresAt
			);
		}
	}
	
	private void hideTvPairSession() {
		showTvPairingChoices();
	}
	
	private void startPairingPolling() {
		stopPairingPolling();
		
		pairingPollRunnable =
		new Runnable() {
			@Override
			public void run() {
				pollPairingStatus();
			}
		};
		
		pairingHandler.post(
		pairingPollRunnable
		);
	}
	
	private void scheduleNextPairingPoll() {
		if (
		pairingPollRunnable == null
		|| pairingSessionId.isEmpty()
		) {
			return;
		}
		
		long delay =
		pairingPollMs > 0
		? pairingPollMs
		: DEFAULT_PAIRING_POLL_MS;
		
		pairingHandler.postDelayed(
		pairingPollRunnable,
		delay
		);
	}
	
	private void stopPairingPolling() {
		if (pairingPollRunnable != null) {
			pairingHandler.removeCallbacks(
			pairingPollRunnable
			);
		}
		
		pairingPollRunning =
		false;
	}
	
	private void pollPairingStatus() {
		if (
		pairingPollRunning
		|| pairingSessionId.isEmpty()
		|| accountApi == null
		) {
			return;
		}
		
		pairingPollRunning =
		true;
		
		accountApi.getTvPairingStatus(
		pairingSessionId,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(
			JSONObject root
			) {
				pairingPollRunning =
				false;
				
				String accessToken =
				findPairingString(
				root,
				"access_token"
				);
				
				if (accessToken.isEmpty()) {
					accessToken =
					findPairingString(
					root,
					"token"
					);
				}
				
				String state =
				findPairingState(
				root
				);
				
				if (!accessToken.isEmpty()) {
					completeTvPairing(
					root,
					accessToken
					);
					
					return;
				}
				
				if (
				"expired".equalsIgnoreCase(
				state
				)
				|| "cancelled".equalsIgnoreCase(
				state
				)
				|| "denied".equalsIgnoreCase(
				state
				)
				|| "completed".equalsIgnoreCase(
				state
				)
				) {
					
					if (
					"completed".equalsIgnoreCase(
					state
					)
					) {
						
						showPairingFailure(
						"This pairing session has already been completed. Generate a new code."
						);
						
					} else {
						
						showPairingFailure(
						"This pairing session expired. Generate a new one."
						);
					}
					
					return;
				}
				
				binding.tvPairStatus
				.setText(
				"Waiting for your phone…"
				);
				
				scheduleNextPairingPoll();
			}
			
			@Override
			public void onError(
			String error
			) {
				pairingPollRunning =
				false;
				
				binding.tvPairStatus
				.setText(
				"Still waiting…"
				);
				
				scheduleNextPairingPoll();
			}
		}
		);
	}
	
	private void completeTvPairing(
	JSONObject root,
	String accessToken
	) {
		stopPairingPolling();
		
		JSONObject user =
		findPairingObject(
		root,
		"user"
		);
		
		JSONObject primaryProfile =
		findPairingObject(
		root,
		"primary_profile"
		);
		
		if (user != null) {
			StreamixSession.saveAuth(
			this,
			accessToken,
			user
			);
			
		} else {
			StreamixSession.saveAccessToken(
			this,
			accessToken
			);
		}
		
		if (primaryProfile != null) {
			StreamixSession.saveSelectedProfile(
			this,
			primaryProfile
			);
		}
		
		binding.tvPairStatus
		.setText(
		"Connected. Loading Streamix…"
		);
		
		/*
* The pairing token is returned once. Save it first, then use
* /auth/me to hydrate the normal account session if the pairing
* response did not include a user object.
*/		
		accountApi.me(
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(
			JSONObject result
			) {
				ensureTvPrimaryProfile();
			}
			
			@Override
			public void onError(
			String error
			) {
				/*
* Token is already persisted. Do not throw away
* the one-time pairing result just because profile
* hydration failed temporarily.
*/				
				finishLoginSuccess();
			}
		}
		);
	}
	
	private void ensureTvPrimaryProfile() {
		if (
		StreamixSession.hasSelectedProfile(
		this
		)
		) {
			finishLoginSuccess();
			return;
		}
		
		accountApi.getProfiles(
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(
			JSONObject root
			) {
				JSONObject profile =
				findPrimaryProfile(
				root
				);
				
				if (profile != null) {
					StreamixSession.saveSelectedProfile(
					LoginActivity.this,
					profile
					);
				}
				
				finishLoginSuccess();
			}
			
			@Override
			public void onError(
			String error
			) {
				finishLoginSuccess();
			}
		}
		);
	}
	
	private JSONObject findPrimaryProfile(
	JSONObject root
	) {
		JSONArray array =
		findProfilesArray(
		root
		);
		
		if (array == null) {
			return null;
		}
		
		JSONObject first =
		null;
		
		for (
		int i = 0;
		i < array.length();
		i++
		) {
			JSONObject profile =
			array.optJSONObject(
			i
			);
			
			if (profile == null) {
				continue;
			}
			
			if (first == null) {
				first =
				profile;
			}
			
			if (
			profile.optBoolean(
			"is_primary",
			false
			)
			) {
				return profile;
			}
		}
		
		return first;
	}
	
	private JSONArray findProfilesArray(
	JSONObject root
	) {
		if (root == null) {
			return null;
		}
		
		JSONArray array =
		root.optJSONArray(
		"profiles"
		);
		
		if (array != null) {
			return array;
		}
		
		array =
		root.optJSONArray(
		"results"
		);
		
		if (array != null) {
			return array;
		}
		
		Object data =
		root.opt(
		"data"
		);
		
		if (data instanceof JSONArray) {
			return (JSONArray) data;
		}
		
		if (data instanceof JSONObject) {
			JSONObject dataObject =
			(JSONObject) data;
			
			array =
			dataObject.optJSONArray(
			"profiles"
			);
			
			if (array == null) {
				array =
				dataObject.optJSONArray(
				"results"
				);
			}
		}
		
		return array;
	}
	
	private String findPairingString(
	JSONObject root,
	String key
	) {
		if (root == null) {
			return "";
		}
		
		String direct =
		root.optString(
		key,
		""
		);
		
		if (
		direct != null
		&& !direct.trim().isEmpty()
		&& !"null".equalsIgnoreCase(
		direct.trim()
		)
		) {
			return direct.trim();
		}
		
		JSONObject[] containers =
		{
			root.optJSONObject(
			"data"
			),
			root.optJSONObject(
			"pairing"
			)
		};
		
		JSONObject data =
		root.optJSONObject(
		"data"
		);
		
		JSONObject nestedPairing =
		data != null
		? data.optJSONObject(
		"pairing"
		)
		: null;
		
		for (
		JSONObject container
		: containers
		) {
			if (container == null) {
				continue;
			}
			
			String value =
			container.optString(
			key,
			""
			);
			
			if (
			value != null
			&& !value.trim().isEmpty()
			&& !"null".equalsIgnoreCase(
			value.trim()
			)
			) {
				return value.trim();
			}
		}
		
		if (nestedPairing != null) {
			String value =
			nestedPairing.optString(
			key,
			""
			);
			
			if (
			value != null
			&& !value.trim().isEmpty()
			&& !"null".equalsIgnoreCase(
			value.trim()
			)
			) {
				return value.trim();
			}
		}
		
		return "";
	}
	
	private JSONObject findPairingObject(
	JSONObject root,
	String key
	) {
		if (root == null) {
			return null;
		}
		
		JSONObject object =
		root.optJSONObject(
		key
		);
		
		if (object != null) {
			return object;
		}
		
		JSONObject data =
		root.optJSONObject(
		"data"
		);
		
		if (data != null) {
			object =
			data.optJSONObject(
			key
			);
			
			if (object != null) {
				return object;
			}
			
			JSONObject pairing =
			data.optJSONObject(
			"pairing"
			);
			
			if (pairing != null) {
				object =
				pairing.optJSONObject(
				key
				);
			}
		}
		
		return object;
	}
	
	private String findPairingState(
	JSONObject root
	) {
		String state =
		findPairingString(
		root,
		"pairing_status"
		);
		
		if (!state.isEmpty()) {
			return state;
		}
		
		state =
		findPairingString(
		root,
		"state"
		);
		
		if (!state.isEmpty()) {
			return state;
		}
		
		Object raw =
		root != null
		? root.opt(
		"status"
		)
		: null;
		
		if (raw instanceof String) {
			return String.valueOf(
			raw
			);
		}
		
		JSONObject data =
		root != null
		? root.optJSONObject(
		"data"
		)
		: null;
		
		raw =
		data != null
		? data.opt(
		"status"
		)
		: null;
		
		return raw instanceof String
		? String.valueOf(
		raw
		)
		: "";
	}
	
	private void showPairingFailure(
	String message
	) {
		stopPairingPolling();
		
		binding.tvPairStatus
		.setText(
		message != null
		&& !message.trim().isEmpty()
		? message.trim()
		: "Unable to pair this TV."
		);
		
		binding.tvPairRetryButton
		.setVisibility(
		View.VISIBLE
		);

		if (isTvDevice) {
			binding.tvPairBackButton.setNextFocusDownId(
			binding.tvPairRetryButton.getId()
			);

			binding.tvPairRetryButton.setNextFocusUpId(
			binding.tvPairBackButton.getId()
			);
		}
		
		binding.tvPairRetryButton
		.requestFocus();
	}
	
	private void resetPairingSession() {
		stopPairingPolling();
		
		pairingSessionId =
		"";
		
		pairingCode =
		"";
		
		pairingDeepLink =
		"";
		
		pairingQrUrl =
		"";
		
		pairingExpiresAt =
		"";
		
		pairingPollMs =
		DEFAULT_PAIRING_POLL_MS;
		
		binding.tvPairQrImage
		.setImageDrawable(
		null
		);
		
		binding.tvPairRetryButton
		.setVisibility(
		View.GONE
		);

		if (isTvDevice) {
			binding.tvPairBackButton.setNextFocusDownId(
			binding.tvPairBackButton.getId()
			);
		}
	}
	
	private Bitmap createPairingQr(
	String payload,
	int size
	) {
		if (
		payload == null
		|| payload.trim().isEmpty()
		) {
			return null;
		}
		
		try {
			
			BitMatrix matrix =
			new QRCodeWriter()
			.encode(
			payload.trim(),
			BarcodeFormat.QR_CODE,
			size,
			size
			);
			
			Bitmap bitmap =
			Bitmap.createBitmap(
			size,
			size,
			Bitmap.Config.ARGB_8888
			);
			
			for (
			int y = 0;
			y < size;
			y++
			) {
				
				for (
				int x = 0;
				x < size;
				x++
				) {
					
					bitmap.setPixel(
					x,
					y,
					matrix.get(
					x,
					y
					)
					? Color.BLACK
					: Color.WHITE
					);
				}
			}
			
			return bitmap;
			
		} catch (Exception e) {
			
			Log.e(
			"StreamixPairing",
			"Unable to generate pairing QR",
			e
			);
			
			return null;
		}
	}
	
	private String formatPairingCode(
	String code
	) {
		String clean =
		code != null
		? code.replaceAll(
		"\\s+",
		""
		)
		: "";
		
		if (clean.length() == 6) {
			return clean.substring(
			0,
			3
			)
			+ " "
			+ clean.substring(
			3
			);
		}
		
		return clean;
	}
	
	private boolean detectTvDevice() {
		UiModeManager manager =
		(UiModeManager)
		getSystemService(
		Context.UI_MODE_SERVICE
		);
		
		if (manager != null) {
			return manager.getCurrentModeType()
			== Configuration.UI_MODE_TYPE_TELEVISION;
		}
		
		int type =
		getResources()
		.getConfiguration()
		.uiMode
		& Configuration.UI_MODE_TYPE_MASK;
		
		return type
		== Configuration.UI_MODE_TYPE_TELEVISION;
	}
	
	private void finishLoginSuccess() {
		/*
		 * Covers successful email login, registration, Google login and
		 * successful TV pairing. This runs asynchronously and NEVER blocks
		 * the normal Streamix login/navigation flow.
		 */
		StreamixFcmManager.registerCurrentToken(this);
		setResult(
		Activity.RESULT_OK
		);

		/*
		 * A verified App Link may have reached Streamix while the phone was
		 * logged out. Resume that exact navigation action after authentication
		 * instead of throwing the user back to Home and making them scan/pay
		 * again. The stored values are navigation context only; the backend still
		 * performs all payment verification and TV-pair approval authorization.
		 */
		if (!isTvDevice) {
			String pendingPaymentUri =
			StreamixDeepLinkStore.consumePendingPaymentUri(
			this
			);

			if (
			pendingPaymentUri != null
			&& !pendingPaymentUri.trim().isEmpty()
			) {
				Intent paymentIntent =
				new Intent(
				this,
				PaymentActivity.class
				);
				paymentIntent.setAction(
				Intent.ACTION_VIEW
				);
				paymentIntent.setData(
				Uri.parse(
				pendingPaymentUri.trim()
				)
				);
				paymentIntent.addFlags(
				Intent.FLAG_ACTIVITY_CLEAR_TOP
				| Intent.FLAG_ACTIVITY_SINGLE_TOP
				);
				startActivity(
				paymentIntent
				);
				finish();
				return;
			}

			String pendingPairingToken =
			StreamixDeepLinkStore.consumePendingPairingToken(
			this
			);

			if (
			pendingPairingToken != null
			&& !pendingPairingToken.trim().isEmpty()
			) {
				Intent pairIntent =
				new Intent(
				this,
				PairTvActivity.class
				);
				pairIntent.putExtra(
				PairTvActivity.EXTRA_PAIRING_TOKEN,
				pendingPairingToken.trim()
				);
				pairIntent.addFlags(
				Intent.FLAG_ACTIVITY_CLEAR_TOP
				| Intent.FLAG_ACTIVITY_SINGLE_TOP
				);
				startActivity(
				pairIntent
				);
				finish();
				return;
			}
		}
		
		Intent intent =
		new Intent(
		this,
		MainActivity.class
		);
		
		intent.addFlags(
		Intent.FLAG_ACTIVITY_CLEAR_TOP
		| Intent.FLAG_ACTIVITY_SINGLE_TOP
		);
		
		startActivity(
		intent
		);
		
		finish();
	}
	
	private void setupSystemBars() {
		Window window =
		getWindow();
		
		if (
		Build.VERSION.SDK_INT
		>= Build.VERSION_CODES.LOLLIPOP
		) {
			window.addFlags(
			WindowManager.LayoutParams
			.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
			);
			
			window.setStatusBarColor(
			Color.TRANSPARENT
			);
			
			window.setNavigationBarColor(
			Color.BLACK
			);
		}
		
		if (
		Build.VERSION.SDK_INT
		>= Build.VERSION_CODES.R
		) {
			WindowCompat.setDecorFitsSystemWindows(
			window,
			false
			);
			
		} else {
			window.getDecorView()
			.setSystemUiVisibility(
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE
			| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
			);
		}
	}
	
	private void showMessage(
	String message
	) {
		Toast.makeText(
		this,
		message != null
		? message
		: "Something went wrong.",
		Toast.LENGTH_SHORT
		).show();
	}
	
	@Override
	public void onBackPressed() {
		if (
		isTvDevice
		&& binding != null
		) {
			if (tvPasswordLoginMode) {
				showTvPairingChoices();
				return;
			}

			if (
			binding.tvPairSessionPanel.getVisibility()
			== View.VISIBLE
			) {
				hideTvPairSession();
				return;
			}
		}

		super.onBackPressed();
	}

	@Override
	protected void onResume() {
		super.onResume();
		
		if (
		isTvDevice
		&& !pairingSessionId.isEmpty()
		&& binding != null
		&& binding.tvPairSessionPanel
		.getVisibility()
		== View.VISIBLE
		) {
			startPairingPolling();
		}
	}
	
	@Override
	protected void onPause() {
		stopPairingPolling();
		
		super.onPause();
	}
	
	@Override
	protected void onDestroy() {
		stopPairingPolling();

		tvPasswordLoginButton = null;
		tvPasswordUiPrepared = false;
		
		if (accountApi != null) {
			accountApi.shutdown();
			accountApi =
			null;
		}
		
		binding =
		null;
		
		super.onDestroy();
	}
}

