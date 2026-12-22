/*
 * Copyright 2023 The TensorFlow Authors. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.google.mediapipe.examples.poselandmarker.fragment

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.google.mediapipe.examples.poselandmarker.BuildConfig
import com.google.mediapipe.examples.poselandmarker.MainActivity
import com.google.mediapipe.examples.poselandmarker.R
import com.google.mediapipe.examples.poselandmarker.databinding.FragmentCameraPermissionBinding

class PermissionsFragment : Fragment(R.layout.fragment_camera_permission) {
    private var denied = false

    private val cameraRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (isResumed) updateAccess()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (BuildConfig.PLAY_OFFLINE) {
            FragmentCameraPermissionBinding.bind(view).readPrivacy.apply {
                isVisible = true
                setOnClickListener { (activity as? MainActivity)?.showLocalPrivacy() }
            }
        }
        denied = savedInstanceState?.getBoolean(KEY_DENIED) ?: denied
        val binding = FragmentCameraPermissionBinding.bind(view)
        binding.dataUse.setText(
            if (BuildConfig.PLAY_OFFLINE) R.string.camera_access_local else R.string.camera_access_sync,
        )
        binding.requestCamera.setOnClickListener { cameraRequest.launch(Manifest.permission.CAMERA) }
        binding.openAppSettings.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${requireContext().packageName}")))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), R.string.camera_access_manual_settings, Toast.LENGTH_LONG).show()
            }
        }
        binding.skipCamera.setOnClickListener { continueWithoutCamera() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_DENIED, denied)
    }

    override fun onResume() {
        super.onResume()
        // Returning from Android settings can grant access without an activity result.
        updateAccess()
    }

    private fun updateAccess() {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.permissions_fragment || parentFragmentManager.isStateSaved) return
        if (hasPermissions(requireContext())) {
            nav.navigate(R.id.action_permissions_to_camera)
            return
        }
        val binding = FragmentCameraPermissionBinding.bind(requireView())
        binding.deniedNotice.isVisible = denied
        binding.openAppSettings.isVisible = denied
        binding.requestCamera.setText(if (denied) R.string.camera_access_retry else R.string.camera_access_allow)
    }

    private fun continueWithoutCamera() {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.permissions_fragment) return
        val previous = nav.previousBackStackEntry?.destination?.id
        if (previous != null && previous != R.id.camera_fragment) {
            nav.popBackStack()
            return
        }
        // On first launch there is no previous page. Never pop back to a scan without access.
        val options = NavOptions.Builder()
            .setPopUpTo(previous ?: R.id.permissions_fragment, true)
            .setLaunchSingleTop(true)
            .build()
        nav.navigate(R.id.challenge_fragment, null, options)
    }

    companion object {
        private const val KEY_DENIED = "camera_access_denied"

        fun hasPermissions(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
}
