package org.mayweb.streamix;

import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

public class ProviderRailAdapter
extends RecyclerView.Adapter<ProviderRailAdapter.ProviderViewHolder> {

    public interface OnProviderClickListener {

        void onProviderClick(
            ProviderInfo provider
        );

        /*
         * Called whenever a provider chip receives TV focus.
         *
         * HomeFragment uses the adapter position so UP from
         * Play / My List / Details can return to the same chip.
         */
        void onProviderFocused(
            int position,
            View providerView
        );

        /*
         * Called when DPAD DOWN is pressed while a provider
         * chip owns focus.
         *
         * HomeFragment decides which hero button is physically
         * closest underneath this provider.
         */
        boolean onProviderNavigateDown(
            int position,
            View providerView
        );
    }


    private final ArrayList<ProviderInfo> providers;

    private final OnProviderClickListener listener;


    public ProviderRailAdapter(
        ArrayList<ProviderInfo> providers,
        OnProviderClickListener listener
    ) {

        this.providers =
            providers;

        this.listener =
            listener;
    }


    @NonNull
    @Override
    public ProviderViewHolder onCreateViewHolder(
        @NonNull ViewGroup parent,
        int viewType
    ) {

        View view =
            LayoutInflater
                .from(
                    parent.getContext()
                )
                .inflate(
                    R.layout.item_provider_chip,
                    parent,
                    false
                );


        return new ProviderViewHolder(
            view
        );
    }


    @Override
    public void onBindViewHolder(
        @NonNull final ProviderViewHolder holder,
        int position
    ) {

        final ProviderInfo provider =
            providers.get(
                position
            );


        holder.providerChipText
            .setText(
                getDisplayName(
                    provider
                )
            );


        holder.itemView
            .setContentDescription(
                "Open "
                    + getDisplayName(
                    provider
                )
            );


        // ====================================================
        // CLICK
        // ====================================================

        holder.itemView
            .setOnClickListener(
                new View.OnClickListener() {

                    @Override
                    public void onClick(
                        View view
                    ) {

                        if (
                            listener != null
                        ) {

                            listener
                                .onProviderClick(
                                    provider
                                );
                        }
                    }
                }
            );


        // ====================================================
        // ANDROID TV FOCUS
        // ====================================================

        holder.itemView
            .setOnFocusChangeListener(
                new View.OnFocusChangeListener() {

                    @Override
                    public void onFocusChange(
                        View view,
                        boolean hasFocus
                    ) {

                        float scale =
                            hasFocus
                                ? 1.08f
                                : 1.0f;


                        view.animate()
                            .cancel();


                        view.animate()
                            .scaleX(
                                scale
                            )
                            .scaleY(
                                scale
                            )
                            .setDuration(
                                140L
                            )
                            .start();


                        if (hasFocus) {

                            view.bringToFront();


                            if (
                                listener != null
                            ) {

                                int adapterPosition =
                                    holder
                                        .getBindingAdapterPosition();


                                if (
                                    adapterPosition
                                        != RecyclerView.NO_POSITION
                                ) {

                                    listener
                                        .onProviderFocused(
                                            adapterPosition,
                                            view
                                        );
                                }
                            }
                        }
                    }
                }
            );


        // ====================================================
        // DPAD DOWN → HERO ACTIONS
        // ====================================================

        holder.itemView
            .setOnKeyListener(
                new View.OnKeyListener() {

                    @Override
                    public boolean onKey(
                        View view,
                        int keyCode,
                        KeyEvent event
                    ) {

                        if (
                            event == null
                                || event.getAction()
                                != KeyEvent.ACTION_DOWN
                        ) {

                            return false;
                        }


                        if (
                            keyCode
                                != KeyEvent.KEYCODE_DPAD_DOWN
                        ) {

                            return false;
                        }


                        int adapterPosition =
                            holder
                                .getBindingAdapterPosition();


                        if (
                            adapterPosition
                                == RecyclerView.NO_POSITION
                        ) {

                            return false;
                        }


                        if (
                            listener != null
                        ) {

                            /*
                             * Returning true prevents Android's
                             * default focus search from jumping
                             * into the sidebar.
                             */
                            return listener
                                .onProviderNavigateDown(
                                    adapterPosition,
                                    view
                                );
                        }


                        return false;
                    }
                }
            );
    }


    @Override
    public int getItemCount() {

        return providers != null
            ? providers.size()
            : 0;
    }


    private String getDisplayName(
        ProviderInfo provider
    ) {

        if (
            provider == null
                || provider.name == null
        ) {

            return "";
        }


        String name =
            provider.name.trim();


        /*
         * Backend names stay untouched.
         * This is UI-only formatting.
         */

        if (
            "Disney Plus"
                .equalsIgnoreCase(
                    name
                )
        ) {

            return "Disney+";
        }


        if (
            "Apple TV Plus"
                .equalsIgnoreCase(
                    name
                )
        ) {

            return "Apple TV+";
        }


        if (
            "Paramount Plus"
                .equalsIgnoreCase(
                    name
                )
        ) {

            return "Paramount+";
        }


        if (
            "Amazon Prime Video"
                .equalsIgnoreCase(
                    name
                )
        ) {

            return "Prime Video";
        }


        return name;
    }


    public static class ProviderViewHolder
    extends RecyclerView.ViewHolder {

        TextView providerChipText;


        public ProviderViewHolder(
            @NonNull View itemView
        ) {

            super(
                itemView
            );


            providerChipText =
                itemView.findViewById(
                    R.id.providerChipText
                );
        }
    }
}