#!/usr/bin/env python3
import os

import aws_cdk as cdk

from infra.data_pipeline_stack import DataPipelineStack
from infra.network_stack import NetworkStack
from infra.api_stack_v2 import APIStackV2
from infra.github_oidc_stack import GitHubOIDCStack
from infra.config import ENVIRONMENTS


app = cdk.App()

# Read environment from the CLI flag, default to dev for local development
target_env = app.node.try_get_context("env") or "dev"
config = ENVIRONMENTS.get(target_env)

if not config:
    raise ValueError(f"Invalid environment: {target_env}. Must be 'dev' or 'prod'.")

cdk_env = cdk.Environment(
    account=os.getenv('CDK_DEFAULT_ACCOUNT'), 
    region=os.getenv('CDK_DEFAULT_REGION')
)

# For GitHub workflow
GitHubOIDCStack(
    app, 
    "GitHubOIDCSetup",
    github_repo="Zac-Kracht@40963817/citibike-analytics@1323434083", 
    env=cdk_env
)

data_pipeline = DataPipelineStack(
    app, 
    f"CitiBike-DataPipeline-{config.env_name}",
    config,
    env=cdk_env
)
network = NetworkStack(
    app,
    f"CitiBike-Network-{config.env_name}",
    config,
    env=cdk_env
)
api = APIStackV2(
    app,
    f"CitiBike-API-{config.env_name}",
    config,
    data_pipeline.live_station_status_table,
    data_pipeline.top_destinations_table,
    network.vpc,
    env=cdk_env
)

app.synth()
